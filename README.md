# Digital Banking System — Microservices

---

## Services Overview

| Service | Port | Responsibility |
|---|---|---|
| api-gateway | 8080 | Single entry point, Rate limiting |
| account-service | 8081 | Account management, Balance |
| transaction-service | 8082 | Money transfers, Transaction history |
| payment-service | 8083 | Razorpay integration, Webhooks |
| fraud-detection-service | 8084 | Real time fraud detection via Redis |
| notification-service | 8085 | Transaction and fraud alerts |

---

## Architecture Flow

```
User → API Gateway (rate limiting)
             ↓
    Account / Transaction / Payment Service
             ↓
        Apache Kafka
             ↓
    ┌────────────────────────┐
    │                        │
Fraud Detection      Notification Service
(Redis patterns)     (local alert sink)
    │
Account Service
(block if fraud)
```

---

## Kafka Topics

| Topic | Publisher | Consumer |
|---|---|---|
| transaction.initiated | Transaction Service | Fraud Detection |
| fraud.check.clean | Fraud Detection | Transaction Service |
| transaction.completed | Transaction Service | Account Service, Notification |
| fraud.detected | Transaction Service | Account Service, Notification |
| payment.completed / payment.failed | Payment Service | Notification |
| verification.required | Fraud Detection | Transaction Service |
| transaction.otp.generated / transaction.refunded | Transaction Service | Notification |
| transaction.initiated.DLT | Fraud Detection | Operator review |

---

## Run the local lab

Use a clean development environment with Python 3, Docker Engine and Compose v2. The lab uses mock payment orders and disposable data. Keep all ports local and use synthetic account details. Never point these tests at a live provider.

```powershell
python scripts/setup.py
docker compose --env-file infra/k8s/bank.env up --build -d --wait --wait-timeout 300
$env:BANK_DEMO_SMOKE="1"
python scripts/smoke.py
k6 run --no-usage-report load/accounts.js
```

The smoke test checks monitoring, creates an account through the gateway on port 8080 and replays a mock order. k6 reads port 8081 directly to isolate account latency. Stop the stack with `docker compose --env-file infra/k8s/bank.env down`.

Setup creates local credentials once. Keep infra/k8s/bank.env private and retain it for the lifetime of the database volume. Use Grafana at http://localhost:3001 with admin and GRAFANA_PASSWORD from that file. Check http://localhost:9090/targets for six Prometheus targets. Each app exposes /actuator/prometheus and health probes. Generate traffic before reading the rate, latency and error panels.

## Payment and failure handling

Send POST /api/v1/payments/create-order with a unique Idempotency-Key header for each logical order. Reuse the key and payload on a retry. See scripts/smoke.py for an example. A completed creation replays the stored response. Conflicting or pending requests return 409. If the provider outcome is uncertain, reconcile the pending order with the provider before trying another key. Webhook handling verifies the signature and locks the payment row during state changes. Database writes and Kafka publication remain separate operations.

Fraud checks retry transient balance read failures up to three total attempts with 150 and 300 ms backoff. The breaker opens at 50% failures after at least five calls and waits 20 seconds before probing. Inspect transaction.initiated.DLT after failures and reconcile the transaction state before replay. These retries apply to reads only.

## Build and validate

Use Java 17, Maven, Python 3 with PyYAML, Terraform 1.5 or newer in the 1.x series, kubectl and kubeconform.

```bash
mvn -B verify
python scripts/check.py
python scripts/setup.py
kubectl kustomize infra/k8s | kubeconform -strict -kubernetes-version 1.32.0 -summary
terraform -chdir=infra/terraform init
terraform -chdir=infra/terraform validate
terraform -chdir=infra/terraform plan
```

## Local Kubernetes deployment

Install Minikube with the Docker driver and allow 4 CPUs and 8 GiB. Run the following after the checks above. Stop Compose first to free local ports.

```bash
terraform -chdir=infra/terraform apply -var="release=dev-2"
kubectl --context banking-lab -n banking get pods,hpa
kubectl --context banking-lab -n banking port-forward svc/api-gateway 8080:8080
```

Terraform runs scripts/cluster.py using local provisioners. Change release for each new application build. The banking-lab profile uses metrics-server and the banking namespace. CPU autoscaling targets 70% for the gateway, account, fraud and notification deployments. Use `minikube -p banking-lab stop` to pause the lab. Terraform destroy only removes Terraform state for these resources. Profile deletion is separate and erases the lab data.

The GitHub Actions workflow verifies builds and infrastructure, starts a disposable Compose stack and runs smoke and k6 tests. Manual dispatch on main also targets a self-hosted banking-lab runner. Configure a protected banking-lab environment and a dedicated trusted runner with persistent state and the local deployment tools before enabling that job.

See [test results and benchmark instructions](BENCHMARK.md). Before sharing an older checkout, rotate previously embedded credentials and review Git history and tracked build outputs for secrets.
