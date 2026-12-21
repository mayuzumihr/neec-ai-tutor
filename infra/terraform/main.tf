# ---------------------------------------------------------------
# フェーズ 0 の基盤: コンテナレジストリ / 実行用 SA / デプロイ用 SA /
# GitHub Actions からの鍵なし認証（Workload Identity Federation）/ Secret
# Cloud SQL はフェーズ 1 以降で追加する（ローカルは compose の PostgreSQL）
# ---------------------------------------------------------------

data "google_project" "this" {}

resource "google_artifact_registry_repository" "app" {
  location      = var.region
  repository_id = "app"
  format        = "DOCKER"
  description   = "ai-tutor のコンテナイメージ"

  cleanup_policies {
    id     = "keep-recent"
    action = "KEEP"
    most_recent_versions {
      keep_count = 10
    }
  }
}

# --- core-api の実行用サービスアカウント ---
resource "google_service_account" "core_api" {
  account_id   = "core-api"
  display_name = "core-api runtime"
}

resource "google_project_iam_member" "core_api" {
  for_each = toset([
    "roles/aiplatform.user",
    "roles/secretmanager.secretAccessor",
    "roles/cloudsql.client",
    "roles/logging.logWriter",
  ])
  project = var.project_id
  role    = each.value
  member  = "serviceAccount:${google_service_account.core_api.email}"
}

# --- web の実行用サービスアカウント（権限は最小限） ---
resource "google_service_account" "web" {
  account_id   = "web-runtime"
  display_name = "web runtime"
}

# --- GitHub Actions 用デプロイ SA ---
resource "google_service_account" "deployer" {
  account_id   = "github-deployer"
  display_name = "GitHub Actions deployer"
}

resource "google_project_iam_member" "deployer" {
  for_each = toset([
    "roles/run.admin",
    "roles/artifactregistry.writer",
    "roles/compute.networkUser",
  ])
  project = var.project_id
  role    = each.value
  member  = "serviceAccount:${google_service_account.deployer.email}"
}

# デプロイ SA が実行用 SA を Cloud Run に割り当てられるようにする
resource "google_service_account_iam_member" "deployer_act_as" {
  for_each           = { core_api = google_service_account.core_api.name, web = google_service_account.web.name }
  service_account_id = each.value
  role               = "roles/iam.serviceAccountUser"
  member             = "serviceAccount:${google_service_account.deployer.email}"
}

# --- Workload Identity Federation（GitHub OIDC） ---
resource "google_iam_workload_identity_pool" "github" {
  workload_identity_pool_id = "github"
  display_name              = "GitHub Actions"
}

resource "google_iam_workload_identity_pool_provider" "github" {
  workload_identity_pool_id          = google_iam_workload_identity_pool.github.workload_identity_pool_id
  workload_identity_pool_provider_id = "github"
  display_name                       = "GitHub OIDC"

  attribute_mapping = {
    "google.subject"       = "assertion.sub"
    "attribute.repository" = "assertion.repository"
    "attribute.ref"        = "assertion.ref"
  }
  # 指定リポジトリ以外からのトークンは受け付けない
  attribute_condition = "assertion.repository == \"${var.github_repo}\""

  oidc {
    issuer_uri = "https://token.actions.githubusercontent.com"
  }
}

resource "google_service_account_iam_member" "deployer_wif" {
  service_account_id = google_service_account.deployer.name
  role               = "roles/iam.workloadIdentityUser"
  member             = "principalSet://iam.googleapis.com/${google_iam_workload_identity_pool.github.name}/attribute.repository/${var.github_repo}"
}

# --- Secret（値は手動で登録する。Terraform state に残さないため） ---
resource "google_secret_manager_secret" "oauth" {
  for_each  = toset(["google-oauth-client-id", "google-oauth-client-secret"])
  secret_id = each.value
  replication {
    auto {}
  }
}

# --- DB パスワード（gcloud で作成済みのものを取り込む。値は Terraform で扱わない） ---
resource "google_secret_manager_secret" "db_password" {
  secret_id = "db-password"
  replication {
    auto {}
  }
}

# --- 教員のメールアドレス一覧（カンマ区切り）。個人情報なので値は手動で登録する ---
resource "google_secret_manager_secret" "teacher_emails" {
  secret_id = "teacher-emails"
  replication {
    auto {}
  }
}

#import {
#  to = google_secret_manager_secret.db_password
#  id = "projects/${var.project_id}/secrets/db-password"
#}


# --- 学習者がアップロードした資料の原本（RAG） ---
# 個人の学習資料なので、公開アクセスは防止し、core-api SA だけが読み書きする
resource "google_storage_bucket" "materials" {
  name                        = "${var.project_id}-materials"
  location                    = var.region
  uniform_bucket_level_access = true
  public_access_prevention    = "enforced"

  # 誤って消した資料を 7 日間は戻せるようにする
  soft_delete_policy {
    retention_duration_seconds = 604800
  }
}

resource "google_storage_bucket_iam_member" "core_api_materials" {
  bucket = google_storage_bucket.materials.name
  role   = "roles/storage.objectAdmin"
  member = "serviceAccount:${google_service_account.core_api.email}"
}
