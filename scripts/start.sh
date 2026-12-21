#!/bin/sh
# For a clean start, run docker compose down -v --remove-orphans before running this script
# Run sh scripts/start.sh to start the stack and deploy models.
# Create products and submit applications separately.
set -eu
# Resolve paths from the repository root and generate only missing service credentials.
cd "$(dirname "$0")/.."
python3 scripts/configure-local.py
docker compose up --build -d postgres cibseven
# Schema updates require a ready database and run before the backend starts.
until docker compose exec -T postgres pg_isready -U insurance -d insurance > /dev/null 2>&1; do sleep 2; done
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U insurance -d insurance < scripts/schema.sql
docker compose up --build -d app
# The products endpoint requires authentication, so an anonymous 401 signals readiness.
printf 'Waiting for CIB seven and the application...\n'
engine_url=${CIBSEVEN_PUBLIC_URL:-http://localhost:8080/engine-rest}
api_url=${INSURANCE_API_URL:-http://localhost:8081}
deadline=$(($(date +%s) + 120))
until curl -fs --max-time 3 "${engine_url%/}/version" >/dev/null &&
    [ "$(curl -s --max-time 3 -o /dev/null -w '%{http_code}' "${api_url%/}/products")" = 401 ]; do
    if [ "$(date +%s)" -ge "$deadline" ]; then
        echo 'Startup timed out. Check docker compose logs app cibseven.' >&2
        exit 1
    fi
    sleep 2
done
python3 scripts/deploy_models.py
printf 'Ready. To create a product, run python3 tools/dev/create_product.py\n'
