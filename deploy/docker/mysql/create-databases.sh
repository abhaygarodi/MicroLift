#!/bin/sh
# Gives each service its own schema and its own user that can reach nothing else.
# Run by the "db-setup" container at every start of the local stack. Everything here is
# "if it does not exist yet", so it is safe to repeat, and a service added later gets its
# schema in a database that already holds data.
set -eu

create_schema() {
  schema="$1"
  user="$2"
  password="$3"
  if [ -z "$password" ]; then
    echo "Missing database password for $user" >&2
    exit 1
  fi
  MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -h"${MYSQL_HOST:-mysql}" -uroot <<SQL
CREATE DATABASE IF NOT EXISTS \`$schema\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS '$user'@'%' IDENTIFIED BY '$password';
GRANT ALL PRIVILEGES ON \`$schema\`.* TO '$user'@'%';
SQL
  echo "Schema $schema is ready"
}

create_schema microlift_auth     microlift_auth     "${AUTH_DB_PASSWORD:-}"
create_schema microlift_campaign microlift_campaign "${CAMPAIGN_DB_PASSWORD:-}"
create_schema microlift_donation microlift_donation "${DONATION_DB_PASSWORD:-}"
create_schema microlift_media    microlift_media    "${MEDIA_DB_PASSWORD:-}"
