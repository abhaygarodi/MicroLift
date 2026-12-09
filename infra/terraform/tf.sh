#!/usr/bin/env bash
# Runs Terraform for one root module against the AWS account you are signed in to.
#
#   infra/terraform/tf.sh whoami                  the account and identity it would use
#   infra/terraform/tf.sh <module> plan [args]    set up, then save a plan and print it
#   infra/terraform/tf.sh <module> apply          apply exactly the saved plan, nothing more
#   infra/terraform/tf.sh <module> <command...>   any other Terraform command (output, ...)
#
# <module> is a folder under infra/terraform: bootstrap, stacks/global, ...
# Sign in first:  aws login --profile microlift --region ap-south-1
# (an SSO or access-key profile works too; AWS_PROFILE picks it, default "microlift" when
# ~/.aws/config exists). With no profile (Jenkins on EC2) the instance's role is used.
# Each module's state is <module>/terraform.tfstate in the bucket <project>-tfstate-<account>,
# which bootstrap creates; on bootstrap's first run the state stays on this machine until the
# apply has made the bucket, then it is moved in.
source "$(dirname "${BASH_SOURCE[0]}")/../../ci/scripts/tools.sh"

usage() {
  sed -n '2,15p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
  exit 2
}
[[ $# -ge 1 ]] || usage

export AWS_REGION="${AWS_REGION:-ap-south-1}"
if [[ -z "${AWS_PROFILE:-}" && -f "$HOME/.aws/config" ]]; then
  export AWS_PROFILE=microlift
fi
project="${TF_VAR_project:-microlift}"
image="microlift-terraform:local"

# Terraform plus the AWS CLI (see Dockerfile), from the pinned images; cached after the first
# build. No build context is sent: the image needs no files from here.
docker build --quiet --tag "$image" \
  --build-arg TERRAFORM_IMAGE="$TERRAFORM_IMAGE" --build-arg AWS_CLI_IMAGE="$AWS_CLI_IMAGE" \
  - <"$REPO_ROOT/infra/terraform/Dockerfile" >/dev/null

# Providers are downloaded into each module's .terraform folder (git-ignored) and stay there.
docker_args=(--rm -e AWS_REGION -e TF_IN_AUTOMATION=1 -e TF_INPUT=0
  -v "$(host_path "$REPO_ROOT/infra/terraform"):/work")

# The AWS library inside Terraform cannot read an "aws login" session, so it is given a
# profile whose credential_process asks the AWS CLI for the signed-in profile's credentials.
# The CLI renews them (they last 15 minutes) for as long as the sign-in is valid.
if [[ -n "${AWS_PROFILE:-}" ]]; then
  if [[ ! -f "$HOME/.aws/config" ]]; then
    echo "Not signed in. Run: aws login --profile $AWS_PROFILE --region $AWS_REGION" >&2
    exit 1
  fi
  aws_config_dir="$CI_OUT/terraform-aws"
  mkdir -p "$aws_config_dir"
  cat >"$aws_config_dir/config" <<EOF
[profile terraform]
credential_process = env -u AWS_PROFILE AWS_CONFIG_FILE=/home/terraform/.aws/config aws configure export-credentials --profile $AWS_PROFILE --format process
region = $AWS_REGION
EOF
  docker_args+=(-v "$(host_path "$HOME/.aws"):/home/terraform/.aws"
    -v "$(host_path "$aws_config_dir"):/terraform-aws:ro"
    -e AWS_CONFIG_FILE=/terraform-aws/config -e AWS_PROFILE=terraform)
fi
# Values are passed by name, so they never appear on a command line.
for name in AWS_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY AWS_SESSION_TOKEN; do
  [[ -n "${!name:-}" ]] && docker_args+=(-e "$name")
done
while read -r name; do
  [[ -n "$name" ]] && docker_args+=(-e "$name")
done < <(compgen -e | grep '^TF_VAR_' || true)

tty=()
[[ -t 0 && -t 1 ]] && tty=(-it)

aws() { docker run "${docker_args[@]}" --entrypoint aws "$image" "$@"; }

if [[ "$1" == whoami ]]; then
  aws sts get-caller-identity --query '[Account, Arn]' --output text
  exit
fi
[[ $# -ge 2 ]] || usage

module="${1%/}"
command="$2"
shift 2
dir="$REPO_ROOT/infra/terraform/$module"
if [[ ! -f "$dir/versions.tf" || "$module" == modules/* ]]; then
  echo "infra/terraform/$module is not a root module" >&2
  exit 2
fi

terraform() { docker run "${tty[@]}" "${docker_args[@]}" -w "/work/$module" "$image" "$@"; }

account="$(aws sts get-caller-identity --query Account --output text | tr -d '\r')"
bucket="$project-tfstate-$account"
override="$dir/backend_override.tf"
backend_config=(-backend-config="bucket=$bucket" -backend-config="key=$module/terraform.tfstate"
  -backend-config="region=$AWS_REGION" -backend-config="use_lockfile=true")

bucket_exists() { aws s3api head-bucket --bucket "$bucket" >/dev/null 2>&1; }

init() {
  if [[ -f "$override" ]]; then
    terraform init -input=false
  else
    terraform init -input=false "${backend_config[@]}"
  fi
}

case "$command" in
  plan)
    if [[ ! -f "$override" ]] && ! bucket_exists; then
      if [[ "$module" != bootstrap ]]; then
        echo "The state bucket $bucket does not exist yet: plan and apply bootstrap first." >&2
        exit 1
      fi
      step "First run: the bootstrap state stays on this machine until the bucket exists"
      printf '%s\n' "# Written by tf.sh for bootstrap's first run; deleted once the state is in S3." \
        'terraform {' '  backend "local" {}' '}' >"$override"
    fi
    init
    terraform plan -input=false -out=.terraform/tfplan "$@"
    ;;
  apply)
    if [[ ! -f "$dir/.terraform/tfplan" ]]; then
      echo "No saved plan: run '$0 $module plan' first and read it." >&2
      exit 1
    fi
    terraform apply -input=false .terraform/tfplan
    rm -f "$dir/.terraform/tfplan"
    if [[ -f "$override" ]]; then
      step "Moving the bootstrap state into s3://$bucket"
      rm "$override"
      terraform init -input=false -migrate-state -force-copy "${backend_config[@]}"
      rm -f "$dir/terraform.tfstate" "$dir/terraform.tfstate.backup"
    fi
    ;;
  *)
    init >/dev/null
    terraform "$command" "$@"
    ;;
esac
