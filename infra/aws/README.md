# Deployment to AWS

The whole platform on one EC2 server, with Docker Compose. That is enough for a demo and costs far less than managed Kafka, PostgreSQL and Redis.

| Resource | Purpose |
|---|---|
| EC2 `t3.large` | Runs `docker-compose.yml` |
| ECR | One image repository per service |
| Parameter Store | The generated database password, encrypted |
| IAM | A role for the server, and one that only the `main` branch of your repository can use to deploy |
| Security group | Ports 8081 to 8084, only from your address. No SSH: use Session Manager instead. |

The server costs roughly 70 US dollars a month while it runs. Remove it with `terraform destroy` when you are done, which also deletes all data.

## Set up

You need Terraform 1.9 or later and AWS credentials on your computer.

```bash
cd infra/aws
terraform init
terraform apply -var "allowed_cidr=$(curl -s https://checkip.amazonaws.com)/32" -var github_repository=OWNER/REPOSITORY
```

If it says that the GitHub identity provider already exists, add `-var create_github_oidc_provider=false`.

Terraform prints four `github_variables`. Add them to the repository under **Settings → Secrets and variables → Actions → Variables**.

## Deploy

Start the workflow **Deploy to AWS** from the **Actions** tab. It builds the images, pushes them to ECR and starts them on the server. Terraform's output `swagger_urls` has the addresses.

## For production

This setup has a single point of failure. The services are ready for more: they keep no state of their own and can run as several replicas, for example on ECS. Kafka, PostgreSQL and Redis would move to MSK, RDS and ElastiCache, with `platform.kafka.replicas=3`.
