# The OpenSearch domain: VPC only (no public endpoint, and a VPC domain can't be made public later), zone aware over
# az_count AZs, dedicated masters, gp3, encrypted at rest and between nodes, HTTPS only.
#
# Access: an IAM resource policy that names the engine role (and allowed_principal_arns), fine-grained access control
# off. Chosen so one apply gives a working domain: with FGAC on, the engine role must also be mapped to a security
# role through the domain's own API, from inside the VPC. IAM can't tell a read from a write (aws.md Step 1), which
# is acceptable for a domain that holds generated benchmark rows only. Shard and replica counts are per index, set by
# the engine (opensearch.index.shards / replicas, aws.md "Index settings"): see the index_primary_shards output.

locals {
  # SIZING_1TB.md section 2: usable share of each volume after the OS reserve (5%) and the service reserve (20%),
  # and the copy of the data that must survive the loss of one data node.
  usable_fraction    = 0.95 * 0.8
  primary_gib        = var.target_total_gib / (1 + var.index_replicas)
  shards_by_size     = ceil(local.primary_gib / 30)
  primary_shards     = ceil(local.shards_by_size / var.data_node_count) * var.data_node_count
  domain_principals  = concat([aws_iam_role.engine.arn], var.allowed_principal_arns)
  storage_after_loss = var.ebs_volume_gib * (var.data_node_count - 1) * local.usable_fraction
}

data "aws_iam_policy_document" "domain_access" {
  statement {
    sid     = "EngineAndAllowedPrincipals"
    actions = ["es:ESHttp*"]
    principals {
      type        = "AWS"
      identifiers = local.domain_principals
    }
    resources = ["${local.domain_arn}/*"]
  }
}

resource "aws_opensearch_domain" "main" {
  domain_name    = var.name_prefix
  engine_version = var.opensearch_version

  cluster_config {
    instance_type          = var.data_node_instance_type
    instance_count         = var.data_node_count
    zone_awareness_enabled = true
    zone_awareness_config {
      availability_zone_count = var.az_count
    }
    dedicated_master_enabled = var.dedicated_master_enabled
    dedicated_master_type    = var.dedicated_master_enabled ? var.dedicated_master_type : null
    dedicated_master_count   = var.dedicated_master_enabled ? var.dedicated_master_count : null
  }

  ebs_options {
    ebs_enabled = true
    volume_type = "gp3"
    volume_size = var.ebs_volume_gib
    iops        = var.ebs_iops
    throughput  = var.ebs_throughput
  }

  vpc_options {
    subnet_ids         = aws_subnet.private[*].id
    security_group_ids = [aws_security_group.domain.id]
  }

  encrypt_at_rest {
    enabled = true
  }

  node_to_node_encryption {
    enabled = true
  }

  domain_endpoint_options {
    enforce_https       = true
    tls_security_policy = "Policy-Min-TLS-1-2-2019-07"
  }

  advanced_options = {
    "rest.action.multi.allow_explicit_index" = "true"
  }

  access_policies = data.aws_iam_policy_document.domain_access.json

  depends_on = [aws_iam_service_linked_role.opensearch]

  lifecycle {
    precondition {
      condition     = var.data_node_count % var.az_count == 0
      error_message = "data_node_count must be a multiple of az_count, so each AZ holds the same number of data nodes."
    }
    precondition {
      condition     = local.storage_after_loss >= var.target_total_gib
      error_message = "ebs_volume_gib too small: data_node_count - 1 nodes must hold target_total_gib after the 5% and 20% reserves (SIZING_1TB.md section 2)."
    }
  }
}
