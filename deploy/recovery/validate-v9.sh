#!/usr/bin/env bash
set -Eeuo pipefail
# Never builds, migrates, starts Spring Boot or activates workers.
if (( $# == 0 )); then
    echo 'Use --jar BACKEND.jar or --classpath-file FILE, then --config-file PRIVATE --database restored_test --baseline FILE' >&2
    exit 2
fi
if [[ "$1" == --classpath-file ]]; then
    (( $# >= 3 )) || { echo 'FAIL classpath file required' >&2; exit 2; }
    classpath="$(cat -- "$2")"
    shift 2
    exec java -cp "$classpath" com.eva.evagita.service.RecoveryValidation "$@"
fi
[[ "$1" == --jar && $# -ge 3 ]] || { echo 'FAIL explicit backend jar required' >&2; exit 2; }
jar="$2"
shift 2
exec java -Dloader.main=com.eva.evagita.service.RecoveryValidation -cp "$jar" \
    org.springframework.boot.loader.launch.PropertiesLauncher "$@"
