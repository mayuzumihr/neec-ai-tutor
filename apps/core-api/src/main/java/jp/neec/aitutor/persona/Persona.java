package jp.neec.aitutor.persona;

/**
 * 学習者が選べる先生役のキャラクター。変わるのは声・見た目（web 側）・口調だけで、
 * 教える内容・ルーブリック・採点はどの先生でも同じ（評価は正式な成績のため）。
 *
 * @param id           保存・API で使う識別子（app_user.persona、conversation_turn.persona）
 * @param voice        Cloud Text-to-Speech の声の名前
 * @param speakingRate 話す速さ（1.0 が標準）
 * @param tone         先生役のシステムプロンプトに足す口調の指示
 */
public record Persona(String id, String name, String description, String voice, double speakingRate, String tone) {
}
