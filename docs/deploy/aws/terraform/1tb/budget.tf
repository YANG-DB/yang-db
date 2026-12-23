# A monthly cost budget with alerts on actual and forecast spend. It covers the whole account, not only this run:
# a budget filtered on the yangdb-run tag reads zero until that tag is activated as a cost allocation tag, and would
# never alert. Activate the tag and add a cost filter if the account runs other things.

resource "aws_budgets_budget" "run" {
  name         = "${var.name_prefix}-monthly"
  budget_type  = "COST"
  limit_amount = tostring(var.budget_limit_usd)
  limit_unit   = "USD"
  time_unit    = "MONTHLY"

  notification {
    comparison_operator        = "GREATER_THAN"
    threshold                  = var.budget_alarm_threshold_percent
    threshold_type             = "PERCENTAGE"
    notification_type          = "ACTUAL"
    subscriber_email_addresses = var.budget_alert_emails
  }

  notification {
    comparison_operator        = "GREATER_THAN"
    threshold                  = var.budget_alarm_threshold_percent
    threshold_type             = "PERCENTAGE"
    notification_type          = "FORECASTED"
    subscriber_email_addresses = var.budget_alert_emails
  }
}
