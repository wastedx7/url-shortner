#!/bin/sh
set -eu

create_db_and_user() {
    db="$1"
    user="$2"
    pass="$3"
    echo "Creating database '$db' and role '$user'..."
    psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<-EOSQL
        DO \$\$
        BEGIN
            IF NOT EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname = '${user}') THEN
                CREATE ROLE ${user} LOGIN PASSWORD '${pass}';
            END IF;
        END
        \$\$;
        SELECT 'CREATE DATABASE ${db} OWNER ${user}'
        WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = '${db}')\gexec
        GRANT ALL PRIVILEGES ON DATABASE ${db} TO ${user};
EOSQL
}

create_db_and_user "auth_db" "${AUTH_DB_USER}" "${AUTH_DB_PASSWORD}"
create_db_and_user "url_db" "${URL_DB_USER}" "${URL_DB_PASSWORD}"
create_db_and_user "analytics_db" "${ANALYTICS_DB_USER}" "${ANALYTICS_DB_PASSWORD}"
