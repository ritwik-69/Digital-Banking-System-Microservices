"""Exercise the packaged Spring app locally with an isolated, disposable H2 database."""
import argparse
import socket
import json
import pathlib
import subprocess
import time
import urllib.request

parser = argparse.ArgumentParser()
parser.add_argument('--jar', type=pathlib.Path, required=True)
parser.add_argument('--h2', type=pathlib.Path, required=True)
parser.add_argument('--k6', default='k6')
parser.add_argument('--java', default='java')
parser.add_argument('--summary', default='k6-summary.json')
args = parser.parse_args()
base = 'http://127.0.0.1:18081'
with socket.socket() as probe:
    probe.bind(("127.0.0.1", 18081))
cmd = [args.java, '-Xmx384m', '-Dloader.path=' + str(args.h2.resolve()),
       '-cp', str(args.jar), 'org.springframework.boot.loader.launch.PropertiesLauncher',
       '--server.address=127.0.0.1', '--server.port=18081',
       '--spring.datasource.url=jdbc:h2:mem:load;MODE=MySQL',
       '--spring.datasource.username=sa', '--spring.datasource.password=',
       '--spring.datasource.driver-class-name=org.h2.Driver',
       '--spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect',
       '--spring.jpa.hibernate.ddl-auto=create-drop', '--spring.kafka.listener.auto-startup=false',
       '--logging.level.root=WARN']
with subprocess.Popen(cmd) as app:
    try:
        for _ in range(100):
            if app.poll() is not None:
                raise SystemExit('Account service did not start')
            try:
                with urllib.request.urlopen(base+'/actuator/health/readiness', timeout=2) as response:
                    if json.load(response)['status'] == 'UP':
                        break
            except OSError:
                pass
            time.sleep(.5)
        else:
            raise SystemExit('Readiness timed out')
        subprocess.run([args.k6, 'run', '--no-usage-report', '--quiet', '--summary-export',
                        args.summary, '-e', 'BASE_URL='+base, 'load/accounts.js'], check=True)
        with urllib.request.urlopen(base+'/actuator/prometheus') as stream:
            metrics = stream.read().decode()
        assert 'http_server_requests_seconds_bucket' in metrics
        assert '/api/v1/accounts/{accountNumber}/balance' in metrics
        print('Verified Prometheus HTTP latency buckets and balance route')
    finally:
        app.terminate()
        app.wait(timeout=20)
