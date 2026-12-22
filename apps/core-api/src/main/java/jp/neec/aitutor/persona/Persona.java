package jp.neec.aitutor.persona;

/**
 * 学習者が選べる先生役のキャラクター。変わるのは声・見た目（web 側）・口調だけで、
 * 教える内容・ルーブリック・採点はどの先生でも同じ（評価は正式な成績のため）。
 *
 * @param id           保存・API で使う識別子（app_user.persona、conversation_turn.persona）
 * @param voice        読み上げモデル（Gemini TTS）の声の ID
 * @param speechStyle  読み上げモデルへの話し方の指示（読み上げられない）。null なら声の持ち味のまま
 * @param pitch        できた声を高くする量（半音。0 ならそのまま）。話し方の指示だけでは高さが安定しないため。その分だけ少し速くもなる
 * @param tone         先生役のシステムプロンプトに足す口調の指示
 */
public record Persona(String id, String name, String description, String voice, String speechStyle,
                      double pitch, String tone) {

    public Persona(String id, String name, String description, String voice, String tone) {
        this(id, name, description, voice, null, 0, tone);
    }
}
