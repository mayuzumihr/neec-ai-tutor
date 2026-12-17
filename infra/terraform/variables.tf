variable "project_id" {
  type        = string
  description = "GCP プロジェクト ID"
}

variable "region" {
  type    = string
  default = "asia-northeast1"
}

variable "github_repo" {
  type        = string
  description = "GitHub リポジトリ（owner/repo 形式）。このリポジトリの Actions だけがデプロイできる"
}
