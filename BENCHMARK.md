# Local verification

## Account balance reads

A standalone run of k6 0.56.0 used 10 virtual users and 1,000 total GET requests against one synthetic account. All 1,000 checks returned status 200 and balance 100. The 95th percentile of HTTP duration was **7.71 ms** for the operation:balance tag. The setup POST was excluded. The Java 17 service used H2 in MySQL compatibility mode on loopback with Kafka listeners disabled. This short test measures a single read path. It does not measure sustained capacity, gateway latency, real MySQL, transfers or payment performance.

To reproduce with Java 17, Maven, Python 3 and k6 on PATH, run from the repository root in PowerShell using the default Maven cache.

```powershell
mvn -B verify
python scripts/benchmark.py --jar account-service/target/account-service-0.0.1-SNAPSHOT.jar --h2 "$HOME/.m2/repository/com/h2database/h2/2.2.224/h2-2.2.224.jar"
```

Check the balance metric in k6-summary.json. Port 18081 must be free. The script stops the temporary Java process after the test. Expect timing to vary by machine.

## Other checks completed

- Maven built all six applications. Seven tests passed, covering payment handling and balance lookup resilience using local test doubles and H2.
- Six local JVMs exposed readiness and metrics. Prometheus scraped all six. All four dashboard expressions returned data during the local load exercise.
- Both Prometheus configurations passed promtool. Compose configuration and the offline consistency checks passed.
- Kustomize rendered 39 resources. Strict kubeconform validation against Kubernetes 1.32.0 passed for all 39.
- Terraform formatting, initialization, validation and plan passed with two proposed additions.

## Still requires a runtime

Docker and Minikube were unavailable during verification. Container builds, MySQL, Redis, Kafka event delivery, the Grafana UI, Kubernetes rollouts and autoscaling remain unverified together. The hosted workflow has not run. No live payment or cloud deployment was attempted.
