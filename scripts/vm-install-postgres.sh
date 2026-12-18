#!/usr/bin/env bash
# VM の中で実行: PostgreSQL 16 + pgvector をインストールし、アプリ用 DB を作る
# 使い方: DB_PASSWORD='<強いパスワード>' sudo -E bash vm-install-postgres.sh
set -euo pipefail

: "${DB_PASSWORD:?DB_PASSWORD を指定してください}"
DB_NAME="${DB_NAME:-tutor}"
DB_USER="${DB_USER:-tutor}"
PG_VER=16

echo "== PostgreSQL 公式リポジトリ（PGDG）を登録 =="
apt-get update
apt-get install -y postgresql-common
/usr/share/postgresql-common/pgdg/apt.postgresql.org.sh -y

echo "== PostgreSQL $PG_VER + pgvector =="
apt-get install -y "postgresql-$PG_VER" "postgresql-$PG_VER-pgvector"

CONF_DIR="/etc/postgresql/$PG_VER/main"

echo "== 接続設定 =="
# VPC 内からの接続を受け付ける（外部 IP は持たないので外からは届かない）
sed -i "s/^#\?listen_addresses.*/listen_addresses = '*'/" "$CONF_DIR/postgresql.conf"
# 小さめの VM 向けのメモリ設定（e2-small = 2GB）
cat >> "$CONF_DIR/postgresql.conf" <<'EOF'

# ---- ai-tutor ----
shared_buffers = 512MB
effective_cache_size = 1GB
work_mem = 8MB
maintenance_work_mem = 128MB
password_encryption = scram-sha-256
EOF

# VPC 内部（10.128.0.0/9）と IAP 範囲からのパスワード接続のみ許可
cat >> "$CONF_DIR/pg_hba.conf" <<EOF

# ---- ai-tutor ----
host    $DB_NAME    $DB_USER    10.128.0.0/9        scram-sha-256
host    $DB_NAME    $DB_USER    35.235.240.0/20     scram-sha-256
EOF

systemctl restart postgresql

echo "== DB とユーザー作成 =="
sudo -u postgres psql -v ON_ERROR_STOP=1 <<EOF
CREATE ROLE $DB_USER LOGIN PASSWORD '$DB_PASSWORD';
CREATE DATABASE $DB_NAME OWNER $DB_USER;
EOF
# 拡張はスーパーユーザーで作る（Flyway 側の CREATE EXTENSION IF NOT EXISTS は何もしない）
sudo -u postgres psql -d "$DB_NAME" -v ON_ERROR_STOP=1 -c "CREATE EXTENSION IF NOT EXISTS vector;"

systemctl enable postgresql
echo "完了: $(sudo -u postgres psql -tAc 'select version()')"
