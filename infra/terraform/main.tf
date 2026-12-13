terraform {
  required_version = ">= 1.5, < 2.0"
}

locals {
  files     = setunion(fileset("${path.module}/../k8s", "*.yaml"), fileset("${path.module}/../k8s", "*.sh"), fileset("${path.module}/../k8s", "*.json"), fileset("${path.module}/../k8s", "*.yml"))
  manifests = sha256(join("", [for file in sort(tolist(local.files)) : filesha256("${path.module}/../k8s/${file}")]))
}

# The lab has its own Minikube profile. No secrets in plans or state.
resource "terraform_data" "lab" {
  input = "banking-lab"
  provisioner "local-exec" {
    working_dir = "${path.module}/../.."
    command     = "python scripts/cluster.py start"
  }
}

resource "terraform_data" "platform" {
  depends_on       = [terraform_data.lab]
  triggers_replace = [local.manifests, var.release]
  provisioner "local-exec" {
    working_dir = "${path.module}/../.."
    command     = "python scripts/cluster.py deploy"
  }
}

variable "release" {
  description = "Change to rebuild application images after a source change."
  type        = string
  default     = "dev-1"
}

output "profile" {
  value = terraform_data.lab.output
}
