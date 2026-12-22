package jp.neec.aitutor.voice;

import java.util.regex.Pattern;

/** 先生の返答（Markdown）を、読み上げ用の文に直す */
public final class SpeechText {

    private SpeechText() {
    }

    /** 1 回の読み上げの上限（文字）。web は文ごとに区切って送る */
    public static final int MAX_CHARS = 1000;

    // コード・図・表は読み上げない。「画面を見てください」などの案内も足さない（先生がセリフの中で言うため）
    private static final Pattern CODE_BLOCK = Pattern.compile("```[\\s\\S]*?(```|$)");
    private static final Pattern INLINE_CODE = Pattern.compile("`([^`]*)`");
    private static final Pattern CITATION = Pattern.compile("\\s*\\[\\d+\\]");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)\\]\\([^)]*\\)");
    private static final Pattern URL = Pattern.compile("https?://\\S+");
    private static final Pattern HEADING_OR_QUOTE = Pattern.compile("(?m)^\\s{0,3}(#{1,6}|>)\\s*");
    private static final Pattern BULLET = Pattern.compile("(?m)^\\s*([-*+]|\\d+[.)])\\s+");
    private static final Pattern EMPHASIS = Pattern.compile("(\\*\\*|__|\\*|~~)");
    private static final Pattern TABLE_RULE = Pattern.compile("(?m)^\\s*\\|?\\s*:?-{3,}.*$");
    private static final Pattern TABLE_ROW = Pattern.compile("(?m)^\\s*\\|.*\\|\\s*$");

    /**
     * 読み上げモデルが読み間違えた語の読み替え（実際の音声で確かめたものだけを足す）。画面の表示は変わらない。
     * 「値」は単独なら「あたい」、「戻り値」「初期値」「デフォルト値」のような複合語なら「ち」なので、前後を見る
     */
    private static final java.util.Map<Pattern, String> READINGS = java.util.Map.of(
            Pattern.compile("(?<!\\p{IsHan})一行"), "いちぎょう", // いっこう
            Pattern.compile("(?<![\\p{IsHan}\\p{IsKatakana}ーA-Za-z0-9]|戻り|返り)値(?!\\p{IsHan})"), "あたい", // ち
            Pattern.compile("(?<!\\p{IsHan})空の(?=配列|リスト|文字列|辞書|集合|行|列|値|オブジェクト|ファイル|テーブル|タプル|状態)"), "からの", // くうの
            Pattern.compile("(?<![A-Za-z_])WHERE(?![A-Za-z_])"), "ウェア", // ホエア
            Pattern.compile("!==?"), " ノットイコール ");

    public static String forSpeech(String markdown) {
        if (markdown == null) return "";
        String s = CODE_BLOCK.matcher(markdown).replaceAll("");
        s = MathSpeech.replace(s);
        s = TABLE_ROW.matcher(s).replaceAll("");
        s = LINK.matcher(s).replaceAll("$1");
        s = URL.matcher(s).replaceAll("リンク");
        // インラインコードの中身は記号を消さずに読むので、いったん退避する
        java.util.List<String> codes = new java.util.ArrayList<>();
        var m = INLINE_CODE.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            codes.add(m.group(1));
            m.appendReplacement(sb, "\u0000" + (codes.size() - 1) + "\u0000");
        }
        m.appendTail(sb);
        s = sb.toString();
        s = CITATION.matcher(s).replaceAll("");
        s = TABLE_RULE.matcher(s).replaceAll("");
        s = HEADING_OR_QUOTE.matcher(s).replaceAll("");
        s = BULLET.matcher(s).replaceAll("");
        s = EMPHASIS.matcher(s).replaceAll("");
        s = s.replace('|', '、');
        for (int i = 0; i < codes.size(); i++) s = s.replace("\u0000" + i + "\u0000", codes.get(i));
        for (var r : READINGS.entrySet()) s = r.getKey().matcher(s).replaceAll(r.getValue());
        return s.replaceAll("\\s+", " ").strip();
    }
}
