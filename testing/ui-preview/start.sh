#!/usr/bin/env bash
set -euo pipefail
repo_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
private_dir="${HOME}/.config/evagita-ui-preview-20261120"
for filename in runtime.env email-key.properties trusted-reference.properties; do
  if [[ ! -f "${private_dir}/${filename}" ]]; then
    printf 'Missing private preview configuration: %s\n' "${filename}" >&2
    exit 1
  fi
done
if [[ -n "${DOCKER_HOST:-}" || "$(docker context show)" != "default" ]]; then
  printf 'STOP: preview startup requires the local default Docker context.
' >&2
  exit 1
fi
compose=(docker compose --project-name evagita-ui-preview-20261120 --env-file "${private_dir}/runtime.env" -f "${repo_dir}/testing/ui-preview/compose.json")
"${compose[@]}" config -q
"${compose[@]}" up -d --pull never --wait --wait-timeout 120
"${compose[@]}" exec -T rabbitmq rabbitmqctl set_policy --vhost / --apply-to queues evagita-ui-preview-dlx '^evagita[.]notification[.]queue$' '{"dead-letter-exchange":"evagita.notification.dlx","dead-letter-routing-key":"notification.dead"}' >/dev/null
curl --max-time 10 --fail --silent --output /dev/null http://127.0.0.1:18191/api/auth/csrf
printf 'Local UI backend ready: http://127.0.0.1:18191; frontend: http://127.0.0.1:5173\n'
