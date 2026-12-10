# Architecture decision records

Each file records one decision: the situation, what was chosen, and what follows from it.
Records are never rewritten; a later record supersedes an earlier one.

| No. | Decision | Status |
|---|---|---|
| [0001](0001-record-architecture-decisions.md) | Record architecture decisions | Accepted |
| [0002](0002-platform-baseline.md) | Spring Boot 4.1, Java 21, MySQL 8.4 | Accepted |
| [0003](0003-identity-and-tokens.md) | Identity, tokens and where they are checked | Accepted |
| [0004](0004-money-and-funds-consistency.md) | Money representation and funds consistency | Accepted |
| [0005](0005-payments-razorpay.md) | Payments through Razorpay, webhook as source of truth | Accepted |
| [0006](0006-files-and-kyc-documents.md) | Storage of media and identity documents | Accepted |
| [0007](0007-service-discovery-and-messaging.md) | Kubernetes discovery, RabbitMQ for events | Accepted |
| [0008](0008-delivery-pipeline-and-gitops.md) | Jenkins pipeline, Argo CD and a separate GitOps repository | Accepted |
| [0009](0009-web-app-sessions-and-api-access.md) | Web app sessions in cookies, API calls through the web server | Accepted |
| [0010](0010-campaign-go-live-and-delete-rules.md) | Campaign go-live and delete rules kept by the campaign service | Accepted |
| [0011](0011-content-security-policy-with-prerendered-pages.md) | Content Security Policy with partially prerendered pages | Accepted |
| [0012](0012-container-images-and-helm-chart.md) | Container images, one Helm chart and the checks before an image is published | Accepted |
| [0013](0013-terraform-state-sign-in-and-account-baseline.md) | Terraform state, signing in to AWS, and the account baseline | Accepted |
| [0014](0014-monitoring-logs-traces-and-alerts.md) | Monitoring, logs, traces and alerts | Accepted |
| [0015](0015-api-versioning.md) | API versioning in the path (`/api/v1`) | Accepted |
| [0016](0016-local-ci.md) | Jenkins, SonarQube and Nexus on this machine until AWS | Accepted |
