variable "region" {
  description = "AWS region. It must have at least az_count Availability Zones."
  type        = string
}

variable "name_prefix" {
  description = "Names the domain and prefixes every other resource; also the value of the yangdb-run tag. OpenSearch domain name rules: 3-28 characters, lowercase letters, digits and hyphens, starting with a letter."
  type        = string
  default     = "yangdb-1tb"

  validation {
    condition     = can(regex("^[a-z][a-z0-9-]{2,27}$", var.name_prefix))
    error_message = "name_prefix must be 3-28 characters of lowercase letters, digits and hyphens, starting with a letter."
  }
}

variable "tags" {
  description = "Tags added to every resource (on top of yangdb-run = name_prefix)."
  type        = map(string)
  default     = {}
}

# ---------------------------------------------------------------- network

variable "vpc_cidr" {
  description = "CIDR of the new VPC. Private subnets take the first az_count /20 blocks, the NAT subnet a /24 near the end."
  type        = string
  default     = "10.40.0.0/16"
}

variable "az_count" {
  description = "Availability Zones for the domain and the private subnets (zone awareness). 3 is what the plan uses."
  type        = number
  default     = 3

  validation {
    condition     = contains([2, 3], var.az_count)
    error_message = "az_count must be 2 or 3 (OpenSearch zone awareness)."
  }
}

variable "nat_gateway" {
  description = "One NAT gateway (in the first AZ) so the private subnets reach the internet: the engine image from ghcr.io, packages, SSM. Without it, set ssm_endpoints = true and bring the image another way."
  type        = bool
  default     = true
}

variable "ssm_endpoints" {
  description = "Interface endpoints for SSM (ssm, ssmmessages, ec2messages) in the private subnets. Not needed when nat_gateway is true."
  type        = bool
  default     = false
}

# ---------------------------------------------------------------- domain

variable "opensearch_version" {
  description = "Domain engine version. The 10M-row reference run (docs/benchmarks/aws/large-standing.json) used OpenSearch 3.9."
  type        = string
  default     = "OpenSearch_3.9"
}

variable "data_node_count" {
  description = "Data nodes. A multiple of az_count. The worked example in SIZING_1TB.md is 9."
  type        = number
  default     = 9

  validation {
    condition     = var.data_node_count >= 2 && floor(var.data_node_count) == var.data_node_count
    error_message = "data_node_count must be a whole number, at least 2."
  }
}

variable "data_node_instance_type" {
  description = "Data node instance type (the .search variant). Check its EBS maximum on the quotas page before raising ebs_volume_gib."
  type        = string
  default     = "r8g.xlarge.search"
}

variable "ebs_volume_gib" {
  description = "gp3 volume per data node, GiB. SIZING_1TB.md section 2 gives the rule; the precondition on the domain checks it against target_total_gib."
  type        = number
  default     = 200
}

variable "ebs_iops" {
  description = "gp3 IOPS per volume; null keeps the service's baseline."
  type        = number
  default     = null
}

variable "ebs_throughput" {
  description = "gp3 throughput per volume (MiB/s); null keeps the service's baseline."
  type        = number
  default     = null
}

variable "dedicated_master_enabled" {
  description = "Three dedicated master nodes (recommended by AWS for production-like domains)."
  type        = bool
  default     = true
}

variable "dedicated_master_type" {
  description = "Dedicated master instance type. 8 GiB of RAM covers up to 30 nodes on OpenSearch 2.17+ per the AWS dedicated-master page."
  type        = string
  default     = "m6g.large.search"
}

variable "dedicated_master_count" {
  description = "Dedicated master count: 3 (AWS refuses one and recommends never an even number)."
  type        = number
  default     = 3

  validation {
    condition     = contains([3, 5], var.dedicated_master_count)
    error_message = "dedicated_master_count must be 3 or 5."
  }
}

variable "target_total_gib" {
  description = "On-disk target, primaries plus replicas, in GiB (1024 = the plan's 1 TiB). Used only for the storage check and the shard-count output."
  type        = number
  default     = 1024
}

variable "index_replicas" {
  description = "Replicas the loaded index ends with (1 in the plan). Used only for the storage check and the shard-count output."
  type        = number
  default     = 1
}

# ---------------------------------------------------------------- access

variable "allowed_principal_arns" {
  description = "Extra IAM principals (role ARNs) allowed to call the domain's HTTP API besides the engine role, e.g. an admin role reaching it from inside the VPC. Empty by default."
  type        = list(string)
  default     = []
}

variable "create_service_linked_role" {
  description = "Create AWSServiceRoleForAmazonOpenSearchService (needed once per account for a VPC domain). Leave false if the account already has it: creating it twice fails."
  type        = bool
  default     = false
}

# ---------------------------------------------------------------- cost

variable "budget_limit_usd" {
  description = "Monthly cost budget for the account, USD. Pick it from your own price lookup; nothing here measured a cost."
  type        = number
}

variable "budget_alarm_threshold_percent" {
  description = "Alert when actual or forecast spend passes this percentage of budget_limit_usd."
  type        = number
  default     = 80
}

variable "budget_alert_emails" {
  description = "Addresses that receive the budget alerts. Keep them in your own tfvars, never in the repository."
  type        = list(string)

  validation {
    condition     = length(var.budget_alert_emails) > 0
    error_message = "Give at least one address in budget_alert_emails."
  }
}
