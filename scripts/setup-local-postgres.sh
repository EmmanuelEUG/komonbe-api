#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKEND_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
SCHEMA_FILE="$BACKEND_DIR/db/init/01-schema.sql"

if [ ! -f "$SCHEMA_FILE" ]; then
  echo "No se encontró el esquema en $SCHEMA_FILE" >&2
  exit 1
fi

echo "== 1. Instalando PostgreSQL y PostGIS =="
sudo pacman -S --needed postgresql postgis

echo "== 2. Inicializando cluster de PostgreSQL si aún no existe =="
if [ ! -s "/var/lib/postgres/data/PG_VERSION" ]; then
  sudo -iu postgres initdb -D /var/lib/postgres/data --locale=C.UTF-8 --encoding=UTF8
fi

echo "== 3. Habilitando e iniciando servicio postgresql =="
sudo systemctl enable --now postgresql

echo "== 4. Creando rol komonbe_user y base de datos komonbe =="
sudo -iu postgres psql -v ON_ERROR_STOP=1 <<'SQL'
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'komonbe_user') THEN
    CREATE ROLE komonbe_user WITH LOGIN PASSWORD 'komonbe_dev_pass';
  ELSE
    ALTER ROLE komonbe_user WITH PASSWORD 'komonbe_dev_pass';
  END IF;
END $$;
SQL

if ! sudo -iu postgres psql -tAc "SELECT 1 FROM pg_database WHERE datname = 'komonbe'" | grep -q 1; then
  sudo -iu postgres createdb -O komonbe_user komonbe
fi

echo "== 5. Activando extensión PostGIS y aplicando 01-schema.sql =="
sudo -iu postgres psql -d komonbe -v ON_ERROR_STOP=1 -c "CREATE EXTENSION IF NOT EXISTS postgis;"
sudo -iu postgres psql -d komonbe -v ON_ERROR_STOP=1 -f "$SCHEMA_FILE"
sudo -iu postgres psql -d komonbe -v ON_ERROR_STOP=1 <<'SQL'
GRANT ALL PRIVILEGES ON DATABASE komonbe TO komonbe_user;
GRANT USAGE, CREATE ON SCHEMA public TO komonbe_user;
GRANT ALL PRIVILEGES ON ALL TABLES IN SCHEMA public TO komonbe_user;
GRANT ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public TO komonbe_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON TABLES TO komonbe_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON SEQUENCES TO komonbe_user;
SQL

echo "== Listo: PostgreSQL + PostGIS configurado para KomonBe (komonbe@localhost:5432) =="
