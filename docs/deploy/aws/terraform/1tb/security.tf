# Security groups. Only the engines reach the domain (HTTPS). Loaders talk to the engines, never to the domain.
# The later change adds the load balancer's group and the engine ingress rules (aws_security_group_rule on these ids).
# No group opens port 22: shell access is SSM Session Manager.

resource "aws_security_group" "engines" {
  name        = "${var.name_prefix}-engines"
  description = "YANG-DB engine instances"
  vpc_id      = aws_vpc.main.id

  egress {
    description = "Domain, image registry and SSM (through the NAT gateway or endpoints)"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = { Name = "${var.name_prefix}-engines" }
}

resource "aws_security_group" "loaders" {
  name        = "${var.name_prefix}-loaders"
  description = "Row loaders: call the engines only"
  vpc_id      = aws_vpc.main.id

  egress {
    description = "Engines, packages and SSM"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = { Name = "${var.name_prefix}-loaders" }
}

resource "aws_security_group" "domain" {
  name        = "${var.name_prefix}-domain"
  description = "OpenSearch domain: HTTPS from the engines only"
  vpc_id      = aws_vpc.main.id

  ingress {
    description     = "HTTPS from the engines"
    from_port       = 443
    to_port         = 443
    protocol        = "tcp"
    security_groups = [aws_security_group.engines.id]
  }

  tags = { Name = "${var.name_prefix}-domain" }
}

resource "aws_security_group" "endpoints" {
  count       = var.ssm_endpoints ? 1 : 0
  name        = "${var.name_prefix}-endpoints"
  description = "SSM interface endpoints: HTTPS from the instances"
  vpc_id      = aws_vpc.main.id

  ingress {
    description     = "HTTPS from engines and loaders"
    from_port       = 443
    to_port         = 443
    protocol        = "tcp"
    security_groups = [aws_security_group.engines.id, aws_security_group.loaders.id]
  }

  tags = { Name = "${var.name_prefix}-endpoints" }
}
