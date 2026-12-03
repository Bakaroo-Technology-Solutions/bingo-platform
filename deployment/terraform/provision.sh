#!/usr/bin/env bash
set -euo pipefail

environment="${1:-}"
action="${2:-apply}"
root="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if [[ "$environment" != "prod" && "$environment" != "test" ]]; then
  echo "Usage: $0 {prod|test} [plan|apply|destroy]" >&2
  exit 64
fi
if [[ "$action" != "plan" && "$action" != "apply" && "$action" != "destroy" ]]; then
  echo "Action must be plan, apply, or destroy." >&2
  exit 64
fi
command -v terraform >/dev/null || { echo "Terraform is required." >&2; exit 1; }

vars="$root/env/$environment.tfvars"
if [[ ! -f "$vars" ]]; then
  echo "Create $vars from $vars.example and provide secrets through TF_VAR_database_admin_password." >&2
  exit 1
fi

cd "$root"
backend="$root/state-backend-$environment.hcl"
if [[ ! -f "$backend" ]]; then
  echo "Encrypted remote state is required. After approval, copy state-backend.hcl.example to $backend and fill the approved backend settings." >&2
  exit 1
fi
if grep -q 'REPLACE_' "$backend"; then
  echo "Replace backend placeholders in $backend before continuing." >&2
  exit 1
fi
shopt -s nullglob
local_states=("$root/terraform.tfstate" "$root"/terraform.tfstate.d/*/terraform.tfstate)
if (( ${#local_states[@]} > 0 )); then
  echo "Local Terraform state exists. Stop: state migration requires the approved backup and owner-authorized procedure in docs/infrastructure/production-database-and-terraform-state-decision.md." >&2
  exit 1
fi
unset TF_LOG TF_LOG_PATH
terraform init -input=false -backend-config="$backend"
terraform workspace select "$environment" 2>/dev/null || terraform workspace new "$environment"

if [[ "$environment" == "test" && "$action" == "apply" ]]; then
  if grep -Eq '^[[:space:]]*route53_zone_id[[:space:]]*=' "$vars"; then
    route53_zone_id="$(sed -nE 's/^[[:space:]]*route53_zone_id[[:space:]]*=[[:space:]]*"([^"]*)".*/\1/p' "$vars" | head -n 1)"
  else
    route53_zone_id="${TF_VAR_route53_zone_id:-}"
  fi
  if [[ -z "$route53_zone_id" && -z "${GODADDY_PAT:-}" ]]; then
    echo "GODADDY_PAT is required to sync the test DNS records. Export the GoDaddy PAT and retry." >&2
    exit 1
  fi
  if [[ -z "$route53_zone_id" ]] && ! command -v python3 >/dev/null; then
    echo "Python 3 is required to update GoDaddy DNS records." >&2
    exit 1
  fi
fi

if [[ "$action" == "plan" ]]; then
  terraform plan -var-file="$vars"
  exit 0
fi

if [[ "$environment" == "prod" ]]; then
  read -r -p "Production $action changes real AWS resources. Type prod-$action to continue: " confirmation
  [[ "$confirmation" == "prod-$action" ]] || { echo "Cancelled." >&2; exit 1; }
else
  read -r -p "Test $action changes AWS test resources. Type test-$action to continue: " confirmation
  [[ "$confirmation" == "test-$action" ]] || { echo "Cancelled." >&2; exit 1; }
fi

terraform "$action" -var-file="$vars"
