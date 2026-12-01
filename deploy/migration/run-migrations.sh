#!/bin/sh

set -eu

# Flyway reads these variables directly. They are deliberately not accepted
# as command-line arguments, so credentials do not appear in process listings.
: "${FLYWAY_URL:?FLYWAY_URL is required}"
: "${FLYWAY_USER:?FLYWAY_USER is required}"
: "${FLYWAY_PASSWORD:?FLYWAY_PASSWORD is required}"
: "${FLYWAY_LOCATIONS:=filesystem:/flyway/sql}"

export FLYWAY_LOCATIONS
# These safety settings are enforced by the runner and cannot be relaxed via
# Compose environment overrides.
export FLYWAY_BASELINE_ON_MIGRATE=false
export FLYWAY_CLEAN_DISABLED=true
export FLYWAY_OUT_OF_ORDER=false
export FLYWAY_VALIDATE_ON_MIGRATE=true

echo "Applying pending Flyway migrations"
if ! flyway migrate; then
    echo "Flyway migration failed; deployment must stop for manual investigation" >&2
    exit 1
fi

echo "Validating Flyway migration state"
if ! flyway info; then
    echo "Flyway info failed" >&2
    exit 1
fi
if ! flyway validate; then
    echo "Flyway validation failed after migration" >&2
    exit 1
fi

echo "Flyway migration phase completed"
