# What the engine, loader and load balancer change needs, nothing more.

output "vpc_id" {
  description = "VPC of the run (load balancer target group)."
  value       = aws_vpc.main.id
}

output "private_subnet_ids" {
  description = "One private subnet per AZ, in AZ order: one engine per subnet, loaders, internal load balancer."
  value       = aws_subnet.private[*].id
}

output "engine_security_group_id" {
  description = "Attach to the engine instances; the domain accepts HTTPS from it."
  value       = aws_security_group.engines.id
}

output "loader_security_group_id" {
  description = "Attach to the loader instances."
  value       = aws_security_group.loaders.id
}

output "domain_security_group_id" {
  description = "The domain's group (HTTPS from the engine group only)."
  value       = aws_security_group.domain.id
}

output "domain_endpoint" {
  description = "The domain's VPC endpoint (host name, no scheme): the engine's opensearch.hosts. Sensitive: don't print it into logs or commit it."
  value       = aws_opensearch_domain.main.endpoint
  sensitive   = true
}

output "engine_role_name" {
  description = "The engine's IAM role (SigV4 to the domain, SSM)."
  value       = aws_iam_role.engine.name
}

output "engine_instance_profile_name" {
  description = "Instance profile wrapping the engine role."
  value       = aws_iam_instance_profile.engine.name
}

output "index_primary_shards" {
  description = "Primary shards for the loaded index (opensearch.index.shards): ceil(primary GiB / 30) rounded up to a multiple of data_node_count. Arithmetic from the inputs, not measured."
  value       = local.primary_shards
}
