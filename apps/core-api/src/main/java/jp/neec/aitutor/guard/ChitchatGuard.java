package jp.neec.aitutor.guard;

import java.util.ArrayList;
import java.util.List;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.conversation.ConversationTurn.Intent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 雑談が続いたら、先生に「学習へ戻るよう促す」指示を足す。
 * 連続数: CHITCHAT で +1、LEARNING で 0 に戻る、CONSULTATION と未分類は数えない（戻しもしない）。
 * 促すのは連続数が threshold の倍数になったときだけ（毎回促してしつこくならないように）。
 */
@Component
public class ChitchatGuard {

    public static final String NUDGE_INSTRUCTION = """

            【今回の返答について】
            学習と関係のない雑談がしばらく続いています。雑談には短く気持ちよく応じたうえで、
            自然な流れで学習に戻るよう促してください（例: 直前に学んでいた内容の続きや、次に学ぶことを提案する）。
            責めたり、説教したりする言い方はしないでください。
            これまでの会話に出てきていない学習内容を「前回やったこと」として作り上げないでください。
            何を学んでいたか会話から分からないときは、今日学びたいことを尋ねてください。
            """;

    private final int threshold;

    public ChitchatGuard(@Value("${tutor.guard.chitchat-threshold:3}") int threshold) {
        if (threshold < 1) throw new IllegalArgumentException("tutor.guard.chitchat-threshold must be >= 1");
        this.threshold = threshold;
    }

    /** 今回の発話を含めた雑談の連続数 */
    public int chitchatStreak(List<ConversationTurn> history, Intent current) {
        List<Intent> intents = new ArrayList<>();
        for (ConversationTurn t : history) {
            if (t.getRole() == ConversationTurn.Role.USER) intents.add(t.getIntent());
        }
        intents.add(current);
        int streak = 0;
        for (Intent i : intents) {
            if (i == Intent.CHITCHAT) streak++;
            else if (i == Intent.LEARNING) streak = 0;
        }
        return streak;
    }

    /**
     * 今回の発話が雑談だった場合に促すことになるか（＝分類結果を待ってから返答を作る必要があるか）。
     * false なら分類を返答生成と並行して行ってよい。
     */
    public boolean mayNudge(List<ConversationTurn> history) {
        return (chitchatStreak(history, null) + 1) % threshold == 0;
    }

    public boolean shouldNudge(List<ConversationTurn> history, Intent current) {
        if (current != Intent.CHITCHAT) return false;
        int streak = chitchatStreak(history, current);
        return streak > 0 && streak % threshold == 0;
    }
}
