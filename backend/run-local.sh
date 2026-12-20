#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ENV_FILE="${ROOT_DIR}/../infra/.env"

if [[ ! -f "$ENV_FILE" ]]; then
    echo "ERROR: Database environment file not found."
    exit 1
fi

set -a
source "$ENV_FILE"
set +a

export SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:5432/${POSTGRES_DB:?}"
export SPRING_DATASOURCE_USERNAME="${POSTGRES_USER:?}"
export SPRING_DATASOURCE_PASSWORD="${POSTGRES_PASSWORD:?}"

export SPRING_DATA_REDIS_HOST="127.0.0.1"
export SPRING_DATA_REDIS_PORT="6379"
export SPRING_DATA_REDIS_PASSWORD="${REDIS_PASSWORD:?}"

exec "${ROOT_DIR}/mvnw" spring-boot:run
