"""Provision and deploy only into a named local Minikube profile."""
import subprocess
import sys
from pathlib import Path
import xml.etree.ElementTree as ET

profile = "banking-lab"
mini = ["minikube", "-p", profile]
kubectl = ["kubectl", "--context", profile]
namespace = kubectl + ["-n", "banking"]


def run(*args):
    subprocess.run(args, check=True)


if __name__ == "__main__":
    if sys.argv[1:] == ["start"]:
        run(*mini, "start", "--driver=docker", "--cpus=4", "--memory=8192", "--keep-context")
        run(*mini, "addons", "enable", "metrics-server")
    elif sys.argv[1:] == ["deploy"]:
        run(*mini, "status")
        run(sys.executable, "scripts/setup.py")
        for item in ET.parse("pom.xml").findall(".//{*}module"):
            name = item.text
            run(*mini, "image", "build", "-t", f"banking/{name}:local", name)
        if not subprocess.check_output(kubectl+["get","namespace","banking","--ignore-not-found","-o","name"]).strip():
            run(*kubectl, "create", "namespace", "banking")
        run(*namespace, "apply", "-k", "infra/k8s")
        # Local image tags are reused between builds.
        for item in ET.parse("pom.xml").findall(".//{*}module"):
            run(*namespace, "rollout", "restart", "deployment/"+item.text)
        run(*namespace, "wait", "--for=condition=Available", "deployment", "--all", "--timeout=480s")
        for item in ET.parse("pom.xml").findall(".//{*}module"):
            run(*namespace, "rollout", "status", "deployment/"+item.text, "--timeout=300s")
    else:
        raise SystemExit("Expected start or deploy")
