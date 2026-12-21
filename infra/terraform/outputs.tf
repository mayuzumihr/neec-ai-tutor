# GitHub リポジトリの Variables に登録する値
output "WIF_PROVIDER" {
  value = google_iam_workload_identity_pool_provider.github.name
}

output "DEPLOYER_SA" {
  value = google_service_account.deployer.email
}

output "CORE_API_SA" {
  value = google_service_account.core_api.email
}

output "WEB_SA" {
  value = google_service_account.web.email
}

output "AR_REPO" {
  value = "${var.region}-docker.pkg.dev/${var.project_id}/${google_artifact_registry_repository.app.repository_id}"
}

output "MATERIAL_BUCKET" {
  value = google_storage_bucket.materials.name
}
