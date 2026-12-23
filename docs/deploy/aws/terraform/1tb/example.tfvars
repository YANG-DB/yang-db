# Placeholders only. Copy to a file outside the repository (or to *.auto.tfvars here, which .gitignore keeps out),
# put your own values in, and never commit it.

region      = "us-east-1"
name_prefix = "example-domain"

data_node_count         = 9
data_node_instance_type = "r8g.xlarge.search"
ebs_volume_gib          = 200

# Extra roles allowed to call the domain's API (the engine role is always allowed). Placeholder account id.
allowed_principal_arns = ["arn:aws:iam::123456789012:role/example-admin"]

# true only if the account has no AWSServiceRoleForAmazonOpenSearchService yet (creating it twice fails).
create_service_linked_role = false

# Placeholder amount: choose it from your own price lookup (SIZING_1TB.md section 5); no cost was measured.
budget_limit_usd               = 100
budget_alarm_threshold_percent = 80
budget_alert_emails            = ["alerts@example.com"]

tags = {
  Project = "example"
}
