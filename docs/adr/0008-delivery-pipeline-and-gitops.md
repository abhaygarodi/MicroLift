# 0008 - Jenkins pipeline, Argo CD and a separate GitOps repository

**Status:** Accepted | **Date:** 2026-11-27

## Context
Version 1 had no pipeline, no scanning and no deployment automation.

## Decision
- Jenkins on EC2 builds and tests every push, with SonarQube as the quality gate, Trivy for
  code, configuration and image scanning, Nexus for Maven artefacts and Amazon ECR for images.
- Images are tagged with the commit SHA and are immutable.
- Deployment is GitOps: Jenkins writes the new tag to a separate `microlift-gitops`
  repository; Argo CD syncs staging automatically; production changes by an approved pull
  request.
- Infrastructure is Terraform. Staging can be created and destroyed with one command;
  production has deletion protection.
- Kubeaudit is not used: its repository was archived in 2024. `trivy config` and Kubernetes
  Pod Security Admission cover the same checks.

## Consequences
Deploy history is a clean git log and a rollback is a revert. Deploy commits do not retrigger
the application pipeline.
