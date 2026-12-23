# Security groups. Only the engines reach the domain (HTTPS). Loaders are meant to call the engines, not the domain:
# the domain refuses them; their egress is open only so they reach the engines, packages and SSM.
# Rules are separate resources (no inline blocks), so the later change can add the load balancer's group and the
# engine ingress rules on these ids without the two fighting over each group's rule set.
# No rule opens port 22: shell access is SSM Session Manager.

resource "aws_security_group" "engines" {
  name        = "${var.name_prefix}-engines"
  description = "YANG-DB engine instances"
  vpc_id      = aws_vpc.main.id

  tags = { Name = "${var.name_prefix}-engines" }
}

resource "aws_security_group" "loaders" {
  name        = "${var.name_prefix}-loaders"
  description = "Row loaders"
  vpc_id      = aws_vpc.main.id

  tags = { Name = "${var.name_prefix}-loaders" }
}

resource "aws_security_group" "domain" {
  name        = "${var.name_prefix}-domain"
  description = "OpenSearch domain: HTTPS from the engines only"
  vpc_id      = aws_vpc.main.id

  tags = { Name = "${var.name_prefix}-domain" }
}

resource "aws_vpc_security_group_egress_rule" "instances" {
  for_each = {
    engines = aws_security_group.engines.id
    loaders = aws_security_group.loaders.id
  }

  security_group_id = each.value
  description       = "Domain or engines, image registry, packages, SSM (through the NAT gateway or endpoints)"
  ip_protocol       = "-1"
  cidr_ipv4         = "0.0.0.0/0"
}

resource "aws_vpc_security_group_ingress_rule" "domain_from_engines" {
  security_group_id            = aws_security_group.domain.id
  description                  = "HTTPS from the engines"
  ip_protocol                  = "tcp"
  from_port                    = 443
  to_port                      = 443
  referenced_security_group_id = aws_security_group.engines.id
}

resource "aws_security_group" "endpoints" {
  count       = var.ssm_endpoints ? 1 : 0
  name        = "${var.name_prefix}-endpoints"
  description = "SSM interface endpoints: HTTPS from the instances"
  vpc_id      = aws_vpc.main.id

  tags = { Name = "${var.name_prefix}-endpoints" }
}

resource "aws_vpc_security_group_ingress_rule" "endpoints_from_instances" {
  for_each = var.ssm_endpoints ? {
    engines = aws_security_group.engines.id
    loaders = aws_security_group.loaders.id
  } : {}

  security_group_id            = aws_security_group.endpoints[0].id
  description                  = "HTTPS from the ${each.key}"
  ip_protocol                  = "tcp"
  from_port                    = 443
  to_port                      = 443
  referenced_security_group_id = each.value
}
