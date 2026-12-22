package jp.neec.aitutor.tutor;

import jp.neec.aitutor.conversation.Stage;
import jp.neec.aitutor.conversation.UnitSnapshot;
import jp.neec.aitutor.evaluation.Evaluation;

/** 単元の学習中に先生のシステムプロンプトへ足す、単元と段階ごとの指示 */
public final class StudyPrompts {

    private StudyPrompts() {
    }

    public static final String FLOW_NOTE = """

            【学習の進め方】
            この会話は単元の学習です。流れは「提示 → 座学 → 演習 → 確認」で、段階は学習者が画面のボタンで進めます。
            今の段階の目的を果たしたら、次の段階へ進むボタンを押すよう学習者に伝えてください。次の段階の内容を先取りしないでください。
            学習者が単元と関係のない話をしたら、これまでの指示どおりに応じてかまいません。
            """;

    static String instruction(Stage stage) {
        return switch (stage) {
            case PRESENT -> """
                    単元の「提示」です。この単元で何を学ぶか、なぜ役に立つかを短く紹介し、学習目標を示してください。
                    そのうえで、この内容について学習者がすでに知っていることや経験を 1 つ尋ねてください。
                    まだ詳しい説明はしないでください（座学で行います）。
                    """;
            case LECTURE -> """
                    単元の「座学」です。参考資料に基づいて、学習目標に沿って内容を順に説明してください。
                    一度に説明するのは 1 つの話題だけにし、説明のたびに理解を確かめる短い質問をしてください。
                    話題ごとに、図・表・短いコードのうち合うものを 1 つ見せながら説明してください。
                    学習者の答えや提示の段階で聞いた経験に合わせて、説明の詳しさや例を調整してください。
                    すべての学習目標を説明し終えたら、演習へ進むボタンを押すよう伝えてください。
                    """;
            case EXERCISE -> """
                    単元の「演習」です。学習目標に沿った問題（コードを書く・説明する・使い分けを選ぶなど）を 1 問ずつ出してください。
                    学習者が詰まったら、答えを教えずにヒントを段階的に出してください。答えには正誤と理由を伝えてください。
                    各学習目標について 1 問以上解いたら、確認へ進むボタンを押すよう伝えてください。
                    """;
            case CHECK -> """
                    単元の「確認」です。この段階の回答で学習目標の達成度を評価します。
                    学習目標ごとに確認の問題を 1 問ずつ出してください（演習と同じ問題は避けてください）。
                    回答の前にヒントや正解を出さないでください（ヒントになる図・表・コードも見せないでください）。回答を受け取ったら、この段階では正誤や正解を伝えず、
                    「回答を受け取りました」と短く返して次の問題へ進んでください（正誤は評価の後に振り返ります）。
                    「分からない」と言われたら、それも回答として受け取り次へ進んでください。
                    すべての学習目標について出題し終えたら、画面の「評価する」ボタンを押すよう伝えてください。
                    """;
            case DONE -> """
                    単元の評価が終わり「振り返り」の段階です。下の評価結果を踏まえ、学習者の質問に答えたり、
                    到達度の低い学習目標を復習したりしてください。確認の問題の正解と解説を求められたら説明してください。
                    評価の結果そのものを変えることはできないので、再評価を約束しないでください。
                    """;
        };
    }

    /** 単元・今の段階・（振り返りなら）最新の評価をまとめた指示 */
    public static String block(UnitSnapshot unit, Stage stage, Evaluation latest) {
        StringBuilder sb = new StringBuilder(FLOW_NOTE)
                .append("\n【学習中の単元】\n")
                .append("単元: ").append(unit.title()).append('\n')
                .append("概要: ").append(unit.summary()).append('\n')
                .append("学習目標:\n");
        unit.objectives().forEach(o -> sb.append("- ").append(o).append('\n'));
        sb.append("\n【今の段階: ").append(stage.label()).append("】\n").append(instruction(stage));
        if (stage == Stage.DONE && latest != null) {
            sb.append("\n【評価結果】\n");
            for (Evaluation.Item i : latest.items()) {
                sb.append("- ").append(i.objective()).append(": ")
                        .append(i.level() == null ? "評価なし" : i.level() + "/" + i.maxLevel())
                        .append("（").append(i.reason()).append("）\n");
            }
        }
        return sb.toString();
    }

    /** 段階の始まりに、学習者の発話の代わりに先生へ渡す合図（会話には保存しない） */
    public static String opening(Stage stage) {
        return "（システムからの合図: 段階が「" + stage.label() + "」になりました。この段階の指示に従って、"
                + "学習者に向けて最初の発言をしてください。この文は学習者の発言ではありません）";
    }
}
