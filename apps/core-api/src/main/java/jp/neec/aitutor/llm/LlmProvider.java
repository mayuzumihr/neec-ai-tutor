package jp.neec.aitutor.llm;

import org.springframework.ai.chat.client.ChatClient;

/**
 * LLM サービスの差し替え口。新しいサービス（例: Vertex AI 経由の Claude）を足すときは、
 * これを実装した Bean を 1 つ追加し、tutor.llm.tiers.*.provider でその id を指定する。
 */
public interface LlmProvider {

    /** 設定で指定する識別子 */
    String id();

    /** 指定の階層設定（モデル・思考量）を既定にした ChatClient.Builder を新しく作る */
    ChatClient.Builder clientBuilder(LlmProperties.Tier tier);
}
