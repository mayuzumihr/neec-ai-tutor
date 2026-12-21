package jp.neec.aitutor.guard;

import static jp.neec.aitutor.conversation.ConversationTurn.Intent.CHITCHAT;
import static jp.neec.aitutor.conversation.ConversationTurn.Intent.CONSULTATION;
import static jp.neec.aitutor.conversation.ConversationTurn.Intent.LEARNING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.conversation.ConversationTurn.Intent;
import org.junit.jupiter.api.Test;

class ChitchatGuardTests {

    final ChitchatGuard guard = new ChitchatGuard(3);

    /** 学習者の発話（intent 付き）と先生の返答を交互に並べた履歴 */
    private static List<ConversationTurn> history(Intent... userIntents) {
        List<ConversationTurn> turns = new ArrayList<>();
        for (Intent i : userIntents) {
            ConversationTurn user = mock(ConversationTurn.class);
            when(user.getRole()).thenReturn(ConversationTurn.Role.USER);
            when(user.getIntent()).thenReturn(i);
            ConversationTurn tutor = mock(ConversationTurn.class);
            when(tutor.getRole()).thenReturn(ConversationTurn.Role.ASSISTANT);
            turns.add(user);
            turns.add(tutor);
        }
        return turns;
    }

    @Test
    void nudgesOnThirdAndSixthConsecutiveChitchat() {
        assertThat(guard.shouldNudge(history(), CHITCHAT)).isFalse();
        assertThat(guard.shouldNudge(history(CHITCHAT), CHITCHAT)).isFalse();
        assertThat(guard.shouldNudge(history(CHITCHAT, CHITCHAT), CHITCHAT)).isTrue();
        assertThat(guard.shouldNudge(history(CHITCHAT, CHITCHAT, CHITCHAT), CHITCHAT)).isFalse();
        assertThat(guard.shouldNudge(history(CHITCHAT, CHITCHAT, CHITCHAT, CHITCHAT, CHITCHAT), CHITCHAT)).isTrue();
    }

    @Test
    void learningResetsStreak() {
        assertThat(guard.chitchatStreak(history(CHITCHAT, CHITCHAT, LEARNING), CHITCHAT)).isEqualTo(1);
        assertThat(guard.shouldNudge(history(CHITCHAT, CHITCHAT, LEARNING), CHITCHAT)).isFalse();
    }

    @Test
    void consultationAndUnclassifiedNeitherCountNorReset() {
        assertThat(guard.chitchatStreak(history(CHITCHAT, CONSULTATION, null, CHITCHAT), CHITCHAT)).isEqualTo(3);
        assertThat(guard.shouldNudge(history(CHITCHAT, CONSULTATION, CHITCHAT), CHITCHAT)).isTrue();
    }

    @Test
    void neverNudgesWhenCurrentIsNotChitchat() {
        assertThat(guard.shouldNudge(history(CHITCHAT, CHITCHAT), LEARNING)).isFalse();
        assertThat(guard.shouldNudge(history(CHITCHAT, CHITCHAT), CONSULTATION)).isFalse();
        assertThat(guard.shouldNudge(history(CHITCHAT, CHITCHAT), null)).isFalse();
    }

    @Test
    void mayNudgeOnlyWhenNextChitchatWouldTrigger() {
        assertThat(guard.mayNudge(history())).isFalse();
        assertThat(guard.mayNudge(history(CHITCHAT))).isFalse();
        assertThat(guard.mayNudge(history(CHITCHAT, CHITCHAT))).isTrue();
        assertThat(guard.mayNudge(history(CHITCHAT, CHITCHAT, LEARNING))).isFalse();
        assertThat(guard.mayNudge(history(CHITCHAT, CHITCHAT, CHITCHAT, CHITCHAT, CHITCHAT))).isTrue();
    }
}
