#!/usr/bin/env bash

set -Eeuo pipefail
umask 077

usage() {
    cat <<'USAGE'
Usage: restore-postgres.sh --dump FILE --target-db DATABASE [options]

Options:
  --globals FILE       Globals/roles dump. Defaults to FILE with .dump replaced
                       by .globals.sql.
  --checksum FILE      SHA-256 sidecar. Defaults to FILE.sha256.
  --globals-checksum FILE
                       Globals SHA-256 sidecar. Defaults to FILE.sha256.
  --schema-checksum FILE
                       Schema SHA-256 sidecar. Defaults to FILE.sha256.
  --require-flyway-history
                       Fail unless public.flyway_schema_history is restored.

The administrative PostgreSQL connection is taken from PGHOST, PGUSER,
PGDATABASE, PGPASSWORD/PGPASSFILE and PGPORT. The target database must already
exist and contain no user objects. It is never dropped or overwritten.
USAGE
}

dump_file=''
globals_file=''
checksum_file=''
globals_checksum_file=''
schema_checksum_file=''
target_db=''
require_flyway_history=0

while [[ $# -gt 0 ]]; do
    case "$1" in
        --dump)
            [[ $# -ge 2 ]] || { echo "--dump requires a value" >&2; exit 2; }
            dump_file="$2"
            shift 2
            ;;
        --globals)
            [[ $# -ge 2 ]] || { echo "--globals requires a value" >&2; exit 2; }
            globals_file="$2"
            shift 2
            ;;
        --checksum)
            [[ $# -ge 2 ]] || { echo "--checksum requires a value" >&2; exit 2; }
            checksum_file="$2"
            shift 2
            ;;
        --globals-checksum)
            [[ $# -ge 2 ]] || { echo "--globals-checksum requires a value" >&2; exit 2; }
            globals_checksum_file="$2"
            shift 2
            ;;
        --schema-checksum)
            [[ $# -ge 2 ]] || { echo "--schema-checksum requires a value" >&2; exit 2; }
            schema_checksum_file="$2"
            shift 2
            ;;
        --target-db)
            [[ $# -ge 2 ]] || { echo "--target-db requires a value" >&2; exit 2; }
            target_db="$2"
            shift 2
            ;;
        --require-flyway-history)
            require_flyway_history=1
            shift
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

[[ -n "$dump_file" ]] || { echo "--dump is required" >&2; exit 2; }
[[ -n "$target_db" ]] || { echo "--target-db is required" >&2; exit 2; }
[[ "$target_db" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]] || {
    echo "Target database name contains unsupported characters" >&2
    exit 2
}

[[ -f "$dump_file" ]] || { echo "Backup archive does not exist" >&2; exit 1; }

if [[ -z "$globals_file" ]]; then
    globals_file="${dump_file%.dump}.globals.sql"
fi
if [[ -z "$checksum_file" ]]; then
    checksum_file="${dump_file}.sha256"
fi
if [[ -z "$globals_checksum_file" ]]; then
    globals_checksum_file="${globals_file}.sha256"
fi
if [[ -z "$schema_checksum_file" ]]; then
    schema_checksum_file="${dump_file%.dump}.schema.sql.sha256"
fi

[[ -f "$globals_file" ]] || { echo "Globals backup does not exist" >&2; exit 1; }
[[ -f "$checksum_file" ]] || { echo "Checksum sidecar does not exist" >&2; exit 1; }
[[ -f "$globals_checksum_file" ]] || { echo "Globals checksum sidecar does not exist" >&2; exit 1; }
[[ -f "$schema_checksum_file" ]] || { echo "Schema checksum sidecar does not exist" >&2; exit 1; }

: "${PGHOST:?PGHOST is required}"
: "${PGUSER:?PGUSER is required}"
: "${PGDATABASE:?PGDATABASE is required}"
if [[ -z "${PGPASSWORD:-}" && -z "${PGPASSFILE:-}" ]]; then
    echo "PGPASSWORD or PGPASSFILE is required" >&2
    exit 2
fi
[[ "$target_db" != "$PGDATABASE" ]] || {
    echo "Target database must differ from the administrative database" >&2
    exit 2
}

globals_restore_file=""
existing_role_prefixes_file=""
cleanup() {
    rm -f -- "$globals_restore_file" "$existing_role_prefixes_file"
}
trap cleanup EXIT

checksum_dir="$(dirname -- "$checksum_file")"
checksum_name="$(basename -- "$checksum_file")"
echo "Verifying backup checksum"
verify_checksum() {
    local sidecar="$1"
    local sidecar_dir sidecar_name
    sidecar_dir="$(dirname -- "$sidecar")"
    sidecar_name="$(basename -- "$sidecar")"
    (cd "$sidecar_dir" && sha256sum -c "$sidecar_name" >/dev/null)
}
verify_checksum "$checksum_file"
verify_checksum "$globals_checksum_file"
verify_checksum "$schema_checksum_file"

echo "Checking archive readability"
pg_restore --list "$dump_file" >/dev/null

target_exists="$(psql -X -v ON_ERROR_STOP=1 -d "$PGDATABASE" -Atqc \
    "SELECT 1 FROM pg_database WHERE datname = '$target_db'")"
[[ "$target_exists" == 1 ]] || {
    echo "Target database does not exist; refusing to create it automatically" >&2
    exit 1
}

target_objects="$(psql -X -v ON_ERROR_STOP=1 -d "$target_db" -Atqc \
    "SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
     WHERE n.nspname NOT IN ('pg_catalog', 'information_schema', 'pg_toast')
       AND c.relkind IN ('r', 'p', 'v', 'm', 'f', 'S')")"
[[ "$target_objects" == 0 ]] || {
    echo "Target database is not empty; refusing to restore over existing objects" >&2
    exit 1
}

target_schemas="$(psql -X -v ON_ERROR_STOP=1 -d "$target_db" -Atqc \
    "SELECT count(*) FROM pg_namespace
     WHERE nspname NOT IN ('pg_catalog', 'information_schema', 'pg_toast', 'public')")"
[[ "$target_schemas" == 0 ]] || {
    echo "Target database contains user schemas; refusing to restore" >&2
    exit 1
}

echo "Restoring PostgreSQL globals"
globals_restore_file="$(mktemp)"
existing_role_prefixes_file="$(mktemp)"

# pg_dumpall emits CREATE ROLE statements, including the administrative role
# used by the target cluster. Keep the role's ALTER statements, but omit only
# CREATE ROLE statements for roles that already exist in the target cluster.
psql -X -v ON_ERROR_STOP=1 -d "$PGDATABASE" -Atqc \
    "SELECT format('CREATE ROLE %I', rolname) FROM pg_roles" \
    > "$existing_role_prefixes_file"
awk '
    NR == FNR { existing[$0] = 1; next }
    /^CREATE ROLE / {
        prefix = $0
        sub(/;[[:space:]]*$/, "", prefix)
        sub(/[[:space:]]+WITH[[:space:]].*$/, "", prefix)
        if (prefix in existing) next
    }
    { print }
' "$existing_role_prefixes_file" "$globals_file" > "$globals_restore_file"
psql -X -v ON_ERROR_STOP=1 -d "$PGDATABASE" --file="$globals_restore_file" >/dev/null

echo "Restoring database archive"
pg_restore \
    --exit-on-error \
    --no-password \
    --dbname="$target_db" \
    "$dump_file"

# Retain strict legacy restore checks, and recognize the tag-free V14 schema.
# A missing history/table is never treated as proof of the V14 migration.
tags_removed=false
history_exists="$(psql -X -v ON_ERROR_STOP=1 -d "$target_db" -Atqc "SELECT to_regclass('public.flyway_schema_history') IS NOT NULL")"
if [[ "$history_exists" == t ]]; then
    tags_removed="$(psql -X -v ON_ERROR_STOP=1 -d "$target_db" -Atqc "SELECT EXISTS(SELECT 1 FROM flyway_schema_history WHERE version='14' AND success)")"
fi
required_tables=(users projects tasks notifications)
expected_primary=4
expected_unique=2
expected_foreign=4
expected_sequences=4
if [[ "$tags_removed" == t ]]; then
    retired_absent="$(psql -X -v ON_ERROR_STOP=1 -d "$target_db" -Atqc "SELECT to_regclass('public.tags') IS NULL AND to_regclass('public.task_tags') IS NULL AND to_regclass('public.tags_id_seq') IS NULL")"
    [[ "$retired_absent" == t ]] || { echo "Retired tag objects remain after V14 restore" >&2; exit 1; }
else
    required_tables+=(tags task_tags)
    expected_primary=6
    expected_unique=3
    expected_foreign=7
    expected_sequences=5
fi
for table in "${required_tables[@]}"; do
    exists="$(psql -X -v ON_ERROR_STOP=1 -d "$target_db" -Atqc \
        "SELECT to_regclass('public.$table') IS NOT NULL")"
    [[ "$exists" == t ]] || {
        echo "Required table is missing after restore: $table" >&2
        exit 1
    }
done

for table in "${required_tables[@]}"; do
    count="$(psql -X -v ON_ERROR_STOP=1 -d "$target_db" -Atqc \
        "SELECT count(*) FROM public.$table")"
    printf 'row_count_%s=%s\n' "$table" "$count"
done

constraint_count() {
    local constraint_type="$1"
    psql -X -v ON_ERROR_STOP=1 -d "$target_db" -Atqc \
        "SELECT count(*) FROM pg_constraint c
         JOIN pg_class r ON r.oid = c.conrelid
         JOIN pg_namespace n ON n.oid = r.relnamespace
         WHERE n.nspname = 'public'
           AND r.relname IN ('users', 'projects', 'tags', 'tasks', 'task_tags', 'notifications')
           AND c.contype = '$constraint_type'"
}

[[ "$(constraint_count p)" == "$expected_primary" ]] || { echo "Unexpected primary key count" >&2; exit 1; }
[[ "$(constraint_count u)" == "$expected_unique" ]] || { echo "Unexpected unique constraint count" >&2; exit 1; }
[[ "$(constraint_count c)" == 3 ]] || { echo "Unexpected check constraint count" >&2; exit 1; }
[[ "$(constraint_count f)" == "$expected_foreign" ]] || { echo "Unexpected foreign key count" >&2; exit 1; }

required_constraints=(
    users_pkey projects_pkey tasks_pkey notifications_pkey
    uk6dotkott2kjsp8vw4d0m25fb7 ukr43af9ap4edm43mmtq01oddj6
    tasks_priority_check tasks_status_check notifications_type_check
    fkhswfwa3ga88vxv1pmboss6jhm fk_tasks_user
    fksfhn82y57i3k9uxww1s007acc fk9y21adhxn0ayjhfocscqox7bh
)
if [[ "$tags_removed" != t ]]; then
    required_constraints+=(tags_pkey task_tags_pkey uk_tag_user_name fk_tags_user fk7xi1reghkj37gqwlr1ujxrxll fkeiqe3k9ent7icelm1cihqn164)
fi
for constraint in "${required_constraints[@]}"; do
    present="$(psql -X -v ON_ERROR_STOP=1 -d "$target_db" -Atqc \
        "SELECT count(*) FROM pg_constraint WHERE conname = '$constraint'")"
    [[ "$present" == 1 ]] || {
        echo "Required constraint is missing after restore: $constraint" >&2
        exit 1
    }
done

required_indexes=(
    users_pkey projects_pkey tasks_pkey
    notifications_pkey uk6dotkott2kjsp8vw4d0m25fb7
    ukr43af9ap4edm43mmtq01oddj6 ux_notifications_event_id
    ux_notifications_overdue_cycle_key
)

if [[ "$tags_removed" != t ]]; then
    required_indexes+=(tags_pkey uk_tag_user_name task_tags_pkey)
fi
for index in "${required_indexes[@]}"; do
    present="$(psql -X -v ON_ERROR_STOP=1 -d "$target_db" -Atqc \
        "SELECT count(*) FROM pg_indexes
         WHERE schemaname = 'public' AND indexname = '$index'")"
    [[ "$present" == 1 ]] || {
        echo "Required index is missing after restore: $index" >&2
        exit 1
    }
done

sequence_count="$(psql -X -v ON_ERROR_STOP=1 -d "$target_db" -Atqc \
    "SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
     WHERE n.nspname = 'public' AND c.relkind = 'S'
       AND c.relname IN ('users_id_seq', 'projects_id_seq', 'tags_id_seq',
                         'tasks_id_seq', 'notifications_id_seq')")"
[[ "$sequence_count" == "$expected_sequences" ]] || { echo "Unexpected identity sequence count" >&2; exit 1; }

flyway_history="$(psql -X -v ON_ERROR_STOP=1 -d "$target_db" -Atqc \
    "SELECT CASE WHEN to_regclass('public.flyway_schema_history') IS NULL
                 THEN 'absent' ELSE 'present' END")"
printf 'flyway_history=%s\n' "$flyway_history"
if (( require_flyway_history == 1 )) && [[ "$flyway_history" != present ]]; then
    echo "flyway_schema_history is required but absent" >&2
    exit 1
fi

echo "Restore verification completed"
