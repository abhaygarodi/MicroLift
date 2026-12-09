# Terraform plus the AWS CLI, built by tf.sh from the two images pinned in ci/scripts/tools.sh.
# The CLI is there to hand Terraform the credentials of an "aws login" or SSO sign-in: the AWS
# library inside Terraform cannot read an "aws login" session itself, so tf.sh points it at
# "aws configure export-credentials" (a credential_process), which also renews them.
ARG TERRAFORM_IMAGE
ARG AWS_CLI_IMAGE

FROM ${TERRAFORM_IMAGE} AS terraform

FROM ${AWS_CLI_IMAGE}
COPY --from=terraform /bin/terraform /usr/local/bin/terraform
# tf.sh lends ~/.aws to $HOME/.aws.
RUN mkdir -p /home/terraform/.aws && chown -R 10001:10001 /home/terraform
ENV HOME=/home/terraform
USER 10001:10001
ENTRYPOINT ["terraform"]
