#!/usr/bin/env bash
# PostgreSQL 用 VM を作成する（Dev Container 内で 1 回だけ実行）
# 使い方: PROJECT_ID=neec-ai-tutor-proto-aa ./scripts/db-vm-create.sh
set -euo pipefail

: "${PROJECT_ID:?PROJECT_ID を指定してください}"
REGION="${REGION:-asia-northeast1}"
ZONE="${ZONE:-asia-northeast1-b}"
VM_NAME="${VM_NAME:-tutor-db}"
MACHINE="${MACHINE:-e2-small}"

gcloud config set project "$PROJECT_ID"

echo "== Compute Engine API =="
gcloud services enable compute.googleapis.com

echo "== VM 作成（外部 IP なし・内部 IP を固定） =="
gcloud compute addresses create "${VM_NAME}-ip" \
  --region="$REGION" --subnet=default || true
INTERNAL_IP=$(gcloud compute addresses describe "${VM_NAME}-ip" --region="$REGION" --format='value(address)')

gcloud compute instances create "$VM_NAME" \
  --zone="$ZONE" \
  --machine-type="$MACHINE" \
  --image-family=ubuntu-2404-lts-amd64 \
  --image-project=ubuntu-os-cloud \
  --boot-disk-size=20GB \
  --boot-disk-type=pd-balanced \
  --network=default \
  --subnet=default \
  --private-network-ip="$INTERNAL_IP" \
  --no-address \
  --shielded-secure-boot \
  --tags=postgres

echo "== 外部 IP なしで apt を使うための Cloud NAT =="
gcloud compute routers create nat-router --network=default --region="$REGION" || true
gcloud compute routers nats create nat-config \
  --router=nat-router --region="$REGION" \
  --auto-allocate-nat-external-ips \
  --nat-all-subnet-ip-ranges || true

echo "== ファイアウォール =="
# SSH は IAP 経由のみ許可（Google の IAP 範囲）
gcloud compute firewall-rules create allow-iap-ssh \
  --network=default --direction=INGRESS --action=ALLOW \
  --rules=tcp:22 --source-ranges=35.235.240.0/20 || true
# 開発用: IAP トンネル経由で 5432 に接続できるようにする
gcloud compute firewall-rules create allow-iap-postgres \
  --network=default --direction=INGRESS --action=ALLOW \
  --rules=tcp:5432 --source-ranges=35.235.240.0/20 --target-tags=postgres || true
# 既定の「どこからでも SSH/RDP」ルールは閉じる
gcloud compute firewall-rules delete default-allow-ssh default-allow-rdp --quiet || true
# 内部通信（Cloud Run の Direct VPC egress → VM:5432）は既定の default-allow-internal で許可される

echo "== 日次スナップショット（7 日保持） =="
gcloud compute resource-policies create snapshot-schedule daily-7d \
  --region="$REGION" --daily-schedule --start-time=18:00 \
  --max-retention-days=7 --on-source-disk-delete=keep-auto-snapshots || true
gcloud compute disks add-resource-policies "$VM_NAME" \
  --zone="$ZONE" --resource-policies=daily-7d || true

echo
echo "VM の内部 IP: $INTERNAL_IP （Cloud Run の DB_HOST に使う）"
echo "次: gcloud compute scp scripts/vm-install-postgres.sh ${VM_NAME}:~ --zone=$ZONE --tunnel-through-iap"
echo "    gcloud compute ssh $VM_NAME --zone=$ZONE --tunnel-through-iap"
