output "github_variables" {
  description = "Add these under Settings > Secrets and variables > Actions > Variables."
  value = {
    AWS_REGION      = var.region
    AWS_DEPLOY_ROLE = aws_iam_role.deploy.arn
    AWS_INSTANCE_ID = aws_instance.server.id
    AWS_NAME        = var.name
  }
}

output "swagger_urls" {
  value = {
    for index, service in local.services :
    service => "http://${aws_instance.server.public_ip}:${8081 + index}/swagger-ui.html"
  }
}
