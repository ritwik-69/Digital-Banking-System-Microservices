"""Create local-only credentials once. Existing values survive restarts."""
from pathlib import Path
import secrets
import os

path = Path(__file__).resolve().parents[1] / "infra/k8s/bank.env"
keys = ["MYSQL_ROOT_PASSWORD","ACCOUNT_PASSWORD","PAYMENT_PASSWORD","TRANSACTION_PASSWORD",
        "GRAFANA_PASSWORD","WEBHOOK_SECRET"]
if path.exists():
    fields = {line.partition("=")[0] for line in path.read_text().splitlines()}
    if set(keys) != fields:
        raise SystemExit("Check existing bank.env fields before starting.")
    print("Using existing bank.env")
else:
    with os.fdopen(os.open(path, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600), "w", newline="\n") as file:
        for key in keys:
            file.write(f"{key}={secrets.token_hex(24)}\n")
    print("Created ignored infra/k8s/bank.env for both Compose and Minikube.")
