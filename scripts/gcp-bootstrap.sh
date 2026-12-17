#!/usr/bin/env bash
# GCP プロジェクトの初期設定（最初に 1 回だけ実行）
# 使い方: PROJECT_ID=xxxx ./scripts/gcp-bootstrap.sh
set -euo pipefail

: "${PROJECT_ID:?PROJECT_ID を指定してください}"
REGION="${REGION:-asia-northeast1}"

gcloud config set project "$PROJECT_ID"
gcloud config set run/region "$REGION"

echo "== API を有効化 =="
gcloud services enable \
  run.googleapis.com \
  artifactregistry.googleapis.com \
  sqladmin.googleapis.com \
  secretmanager.googleapis.com \
  aiplatform.googleapis.com \
  storage.googleapis.com \
  pubsub.googleapis.com \
  iam.googleapis.com \
  iamcredentials.googleapis.com \
  sts.googleapis.com \
  cloudresourcemanager.googleapis.com \
  speech.googleapis.com \
  texttospeech.googleapis.com \
  logging.googleapis.com

echo "== Terraform state 用バケット =="
BUCKET="gs://${PROJECT_ID}-tfstate"
if ! gcloud storage buckets describe "$BUCKET" >/dev/null 2>&1; then
  gcloud storage buckets create "$BUCKET" \
    --location="$REGION" \
    --uniform-bucket-level-access \
    --public-access-prevention
fi
gcloud storage buckets update "$BUCKET" --versioning

echo "完了。次は infra/terraform で terraform init を実行してください。"
