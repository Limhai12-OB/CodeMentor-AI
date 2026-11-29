#!/bin/sh
# Creates the CodeMentor database, a non-superuser application role and the pgvector extension
# (SECURITY_ARCHITECTURE.md §12). Runs once, on first start of an empty data volume.
set -eu

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
  -v app_user="$CODEMENTOR_DB_USER" -v app_password="$CODEMENTOR_DB_PASSWORD" \
  -v app_db="$CODEMENTOR_DB_NAME" <<'SQL'
CREATE ROLE :"app_user" LOGIN PASSWORD :'app_password' NOSUPERUSER NOCREATEDB NOCREATEROLE;
CREATE DATABASE :"app_db" OWNER :"app_user";
SQL

# The vector extension needs superuser rights to create; the app role then owns everything else.
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$CODEMENTOR_DB_NAME" <<'SQL'
CREATE EXTENSION IF NOT EXISTS vector;
SQL
