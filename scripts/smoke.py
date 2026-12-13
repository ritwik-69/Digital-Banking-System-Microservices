"""Local disposable Compose smoke test. Never run with a real payment provider."""
import json
import os
import time
import urllib.request
import uuid


def fetch(port, path, body=None, headers=None):
    request = urllib.request.Request(
        f"http://127.0.0.1:{port}{path}",
        data=None if body is None else json.dumps(body).encode(),
        headers={"Content-Type": "application/json", **(headers or {})})
    with urllib.request.urlopen(request, timeout=8) as response:
        return json.load(response)


def ready():
    for _ in range(90):
        try:
            targets = fetch(9090, "/api/v1/targets")["data"]["activeTargets"]
            dashboard = fetch(3001, "/api/health")
            if (len(targets) == 6 and all(t["health"] == "up" for t in targets)
                    and dashboard["database"] == "ok"):
                return
        except OSError:
            pass
        time.sleep(3)
    raise RuntimeError("Monitoring did not become ready")


if os.getenv("BANK_DEMO_SMOKE") != "1":
    raise SystemExit("Only run against the local mock stack with BANK_DEMO_SMOKE=1")
ready()
key = uuid.uuid4().hex
account = fetch(8080, "/api/v1/accounts", {
    "email": key+"@example.test", "phone": str(time.time_ns())[-10:],
    "accountHolderName": "Integration Test", "accountType": "SAVINGS", "initialDeposit": 100
})
number = account["accountNumber"]
assert fetch(8080, f"/api/v1/accounts/{number}/balance") == 100
order = {"accountNumber": number, "amount": 10, "description": "local smoke test"}
responses = [fetch(8080, "/api/v1/payments/create-order", order, {"Idempotency-Key": key})
             for _ in range(2)]
assert responses[0] == responses[1]
assert responses[0]["razorpayOrderId"].startswith("mock_")
print("Monitoring, gateway, account read and mock payment replay passed")
