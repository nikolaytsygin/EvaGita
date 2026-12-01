# Flyway CLI is pinned by both the immutable version and digest.
# The digest was inspected locally; it must be refreshed deliberately when
# the Flyway runtime is upgraded.
FROM flyway/flyway:12.4.0@sha256:5be18367a9b3979a9f37234c371b80da457a448fb9577bd94d4bf24d923fafac

ARG GIT_SHA

RUN test -n "${GIT_SHA}"

LABEL org.opencontainers.image.source="https://github.com/nikolaytsygin/EvaGita" \
      org.opencontainers.image.version="${GIT_SHA}" \
      org.opencontainers.image.revision="${GIT_SHA}"

# The official Flyway image contains the PostgreSQL JDBC driver. Only the
# migrations and the runner are copied from this repository; no application
# source, configuration or credentials are included in the image.
COPY backend/src/main/resources/db/migration /flyway/sql
COPY deploy/migration/run-migrations.sh /usr/local/bin/run-migrations.sh
RUN chmod 0555 /usr/local/bin/run-migrations.sh

ENTRYPOINT ["/usr/local/bin/run-migrations.sh"]
