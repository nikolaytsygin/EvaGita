#!/usr/bin/env bash

set -Eeuo pipefail
umask 077

usage() {
    cat <<'USAGE'
Usage: backup-postgres.sh --output-dir DIRECTORY [--prefix PREFIX]

The PostgreSQL connection is taken from the standard PG* environment variables.
Use PGPASSWORD only through the environment or use PGPASSFILE; credentials are
never accepted as command-line arguments.
USAGE
}

output_dir=''
prefix='evagita'

while [[ $# -gt 0 ]]; do
    case "$1" in
        --output-dir)
            [[ $# -ge 2 ]] || { echo "--output-dir requires a value" >&2; exit 2; }
            output_dir="$2"
            shift 2
            ;;
        --prefix)
            [[ $# -ge 2 ]] || { echo "--prefix requires a value" >&2; exit 2; }
            prefix="$2"
            shift 2
            ;;
        --help|-h)
            usage
            exit 0
            ;;
        *)
            echo "Unknown argument: $1" >&2
            usage >&2
            exit 2
            ;;
    esac
done

[[ -n "$output_dir" ]] || { echo "--output-dir is required" >&2; exit 2; }
[[ "$prefix" =~ ^[A-Za-z0-9._-]+$ ]] || {
    echo "Prefix contains unsupported characters" >&2
    exit 2
}

: "${PGHOST:?PGHOST is required}"
: "${PGUSER:?PGUSER is required}"
: "${PGDATABASE:?PGDATABASE is required}"
if [[ -z "${PGPASSWORD:-}" && -z "${PGPASSFILE:-}" ]]; then
    echo "PGPASSWORD or PGPASSFILE is required" >&2
    exit 2
fi

mkdir -p -- "$output_dir"
chmod 0700 -- "$output_dir"

# A descriptor lock is shared by manual and systemd invocations. The lock file
# itself is intentionally kept outside backup sets and is safe to leave behind
# because ownership is held by the open descriptor, not by its pathname.
lock_file="$output_dir/.backup.lock"
exec 9>"$lock_file"
if ! flock -n 9; then
    echo "Another PostgreSQL backup is already running for $output_dir" >&2
    exit 1
fi
chmod 0600 -- "$lock_file"

timestamp="$(date -u +%Y%m%dT%H%M%SZ)"
base_name="${prefix}-${timestamp}"
work_dir="$(mktemp -d "$output_dir/.${base_name}.XXXXXX")"
declare -a moved_files=()

cleanup() {
    local status=$?
    trap - EXIT

    rm -rf -- "$work_dir"
    if (( status != 0 )); then
        local path
        for path in "${moved_files[@]}"; do
            rm -f -- "$path"
        done
    fi

    exit "$status"
}
trap cleanup EXIT

dump_name="${base_name}.dump"
globals_name="${base_name}.globals.sql"
schema_name="${base_name}.schema.sql"
complete_name="${base_name}.complete"

for name in "$dump_name" "$globals_name" "$schema_name" \
            "${dump_name}.sha256" "${globals_name}.sha256" "${schema_name}.sha256" \
            "$complete_name"; do
    if [[ -e "$output_dir/$name" ]]; then
        echo "Refusing to overwrite existing backup artifact: $name" >&2
        exit 1
    fi
done

echo "Creating PostgreSQL custom-format backup"
pg_dump \
    --format=custom \
    --no-password \
    --file="$work_dir/$dump_name" \
    --dbname="$PGDATABASE"
[[ -s "$work_dir/$dump_name" ]] || { echo "Custom archive is empty" >&2; exit 1; }

echo "Creating PostgreSQL globals backup"
pg_dumpall \
    --globals-only \
    --no-password \
    --file="$work_dir/$globals_name"
[[ -s "$work_dir/$globals_name" ]] || { echo "Globals dump is empty" >&2; exit 1; }

echo "Creating schema-only backup"
pg_dump \
    --schema-only \
    --no-password \
    --file="$work_dir/$schema_name" \
    --dbname="$PGDATABASE"
[[ -s "$work_dir/$schema_name" ]] || { echo "Schema dump is empty" >&2; exit 1; }

echo "Checking archive readability"
pg_restore --list "$work_dir/$dump_name" >/dev/null

(
    cd "$work_dir"
    sha256sum "$dump_name" > "${dump_name}.sha256"
    sha256sum "$globals_name" > "${globals_name}.sha256"
    sha256sum "$schema_name" > "${schema_name}.sha256"
    sha256sum -c "${dump_name}.sha256" >/dev/null
    sha256sum -c "${globals_name}.sha256" >/dev/null
    sha256sum -c "${schema_name}.sha256" >/dev/null
)

: > "$work_dir/$complete_name"

for name in "$dump_name" "$globals_name" "$schema_name" \
            "${dump_name}.sha256" "${globals_name}.sha256" "${schema_name}.sha256" \
            "$complete_name"; do
    mv -- "$work_dir/$name" "$output_dir/$name"
    moved_files+=("$output_dir/$name")
    chmod 0600 -- "$output_dir/$name"
done

prune_old_backups() {
    local retention_minutes=$((14 * 24 * 60))
    local marker marker_base path
    local -a markers=()

    shopt -s nullglob
    markers=("$output_dir"/"$prefix"-*.complete)
    shopt -u nullglob

    ((${#markers[@]} > 1)) || return 0
    mapfile -t markers < <(printf '%s\n' "${markers[@]}" | sort)

    for marker in "${markers[@]:0:${#markers[@]}-1}"; do
        marker_base="${marker%.complete}"
        local -a set_files=(
            "$marker_base.dump"
            "$marker_base.globals.sql"
            "$marker_base.schema.sql"
            "$marker_base.dump.sha256"
            "$marker_base.globals.sql.sha256"
            "$marker_base.schema.sql.sha256"
            "$marker"
        )
        local removable=1
        for path in "${set_files[@]}"; do
            if [[ ! -f "$path" ]] || ! find "$path" -maxdepth 0 -mmin "+$retention_minutes" -print -quit | grep -q .; then
                removable=0
                break
            fi
        done
        if (( removable == 1 )); then
            rm -f -- "${set_files[@]}"
        fi
    done
}

prune_old_backups

echo "Backup artifacts created in $output_dir"
printf '%s\n' "$output_dir/$dump_name"
printf '%s\n' "$output_dir/$globals_name"
printf '%s\n' "$output_dir/$schema_name"
