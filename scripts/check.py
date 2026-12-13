"""Offline checks for deployment configuration, without printing secrets."""
from pathlib import Path
import json
import xml.etree.ElementTree as ET
import yaml

root = Path("infra/k8s")
services = {node.text for node in ET.parse("pom.xml").findall(".//{*}module")}
compose = yaml.safe_load(Path("docker-compose.yml").read_text())["services"]
monitoring = Path("infra/monitoring")
assert len(services) == 6
for file in ("dashboard.json", "datasource.yml", "provider.yml"):
    assert (root/file).read_bytes() == (monitoring/file).read_bytes()
assert (root/"mysql-init.sh").read_bytes() == Path("infra/mysql/init.sh").read_bytes()
for folder in [root,monitoring]:
    jobs = yaml.safe_load((folder/"prometheus.yml").read_text())["scrape_configs"]
    assert {job["job_name"] for job in jobs} == services
panels = json.loads((root/"dashboard.json").read_text())["panels"]
assert len(panels) == 4 and all(p["targets"][0]["expr"] for p in panels)
for name in services:
    source = Path(name)
    assert (source/"Dockerfile").exists()
    app = yaml.safe_load((source/"src/main/resources/application.yml").read_text(encoding="utf8"))
    docs = list(yaml.safe_load_all((root/(name+".yaml")).read_text()))
    deploy, svc, metrics = docs[:3]
    container = deploy["spec"]["template"]["spec"]["containers"][0]
    assert compose[name]["image"] == container["image"]
    assert svc["spec"]["ports"][0]["port"] == app["server"]["port"] == container["ports"][0]["containerPort"]
    assert metrics["spec"]["clusterIP"] == "None"
    assert all(k in container for k in ["resources","readinessProbe","livenessProbe","startupProbe"])
    assert compose[name]["environment"]["PAYMENTS_MOCK"] == "true"
print("Verified ports, images, probes, scrape jobs and dashboards for six services")
