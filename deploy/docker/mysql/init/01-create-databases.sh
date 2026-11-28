#!/bin/sh
# Runs once, when the MySQL data volume is first created.
# Each service gets its own schema and its own user that can reach nothing else.
set -eu

create_schema() {
  schema="$1"
  user="$2"
  password="$3"
  if [ -z "$password" ]; then
    echo "Missing database password for $user" >&2
    exit 1
  fi
  mysql --protocol=socket -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
CREATE DATABASE IF NOT EXISTS \`$schema\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS '$user'@'%' IDENTIFIED BY '$password';
GRANT ALL PRIVILEGES ON \`$schema\`.* TO '$user'@'%';
SQL
}

create_schema microlift_auth     microlift_auth     "${AUTH_DB_PASSWORD:-}"
create_schema microlift_campaign microlift_campaign "${CAMPAIGN_DB_PASSWORD:-}"
create_schema microlift_donation microlift_donation "${DONATION_DB_PASSWORD:-}"
