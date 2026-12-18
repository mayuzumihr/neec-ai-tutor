#!/usr/bin/env bash
set -euo pipefail

# gcloud 設定ディレクトリの所有者をそろえる（named volume 対策）
sudo chown -R vscode:vscode /home/vscode/.config/gcloud /home/vscode/.m2 /home/vscode/.npm /home/vscode/.claude || true

# Claude Code（ネイティブ版）をコンテナ内に入れる場合はコメントを外す
curl -fsSL https://claude.ai/install.sh | bash

echo "== versions =="
java -version 2>&1 | head -1
mvn -v | head -1
node -v
python3 --version
terraform -version | head -1
gcloud --version | head -1
