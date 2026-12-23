# The engine role: an EC2 instance profile, no access keys, no SSH. SigV4 calls to the domain with the same HTTP
# actions as the CloudFormation stack's task role (docs/deploy/aws.md Step 1, yangdb-ecs.yaml), plus SSM's managed
# policy so Session Manager and Run Command reach the instance.

data "aws_partition" "current" {}

data "aws_caller_identity" "current" {}

locals {
  # The CloudFormation task role's list (yangdb-ecs.yaml); the domain's access policy uses the same one.
  opensearch_http_actions = ["es:ESHttpGet", "es:ESHttpHead", "es:ESHttpPost", "es:ESHttpPut", "es:ESHttpDelete"]
  domain_arn              = "arn:${data.aws_partition.current.partition}:es:${var.region}:${data.aws_caller_identity.current.account_id}:domain/${var.name_prefix}"
}

data "aws_iam_policy_document" "ec2_assume" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "Service"
      identifiers = ["ec2.amazonaws.com"]
    }
  }
}

resource "aws_iam_role" "engine" {
  name               = "${var.name_prefix}-engine"
  description        = "YANG-DB engine instances: SigV4 to the benchmark domain, SSM"
  assume_role_policy = data.aws_iam_policy_document.ec2_assume.json
}

data "aws_iam_policy_document" "engine_opensearch" {
  statement {
    sid       = "OpenSearchHttp"
    actions   = local.opensearch_http_actions
    resources = [local.domain_arn, "${local.domain_arn}/*"]
  }
}

resource "aws_iam_role_policy" "engine_opensearch" {
  name   = "opensearch-http"
  role   = aws_iam_role.engine.id
  policy = data.aws_iam_policy_document.engine_opensearch.json
}

resource "aws_iam_role_policy_attachment" "engine_ssm" {
  role       = aws_iam_role.engine.name
  policy_arn = "arn:${data.aws_partition.current.partition}:iam::aws:policy/AmazonSSMManagedInstanceCore"
}

resource "aws_iam_instance_profile" "engine" {
  name = "${var.name_prefix}-engine"
  role = aws_iam_role.engine.name
}

resource "aws_iam_service_linked_role" "opensearch" {
  count            = var.create_service_linked_role ? 1 : 0
  aws_service_name = "opensearchservice.amazonaws.com"
}
