# The 1 TB benchmark cluster: network, OpenSearch VPC domain, engine IAM role, budget alarm.
# Plan and reasoning: docs/benchmarks/SIZING_1TB.md. Engines, loaders, the load balancer and the run workflow come in a
# later change and read this module's outputs.
#
# No backend block: state is local unless you add your own backend (README, "State"). Never commit state.

terraform {
  required_version = ">= 1.5.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = ">= 5.0, < 7.0"
    }
  }
}

provider "aws" {
  region = var.region

  default_tags {
    tags = merge(var.tags, {
      "yangdb-run" = var.name_prefix
    })
  }
}
