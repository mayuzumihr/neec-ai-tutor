package jp.neec.aitutor.evaluation;

import java.util.List;
import jp.neec.aitutor.conversation.Conversation;
import jp.neec.aitutor.conversation.ConversationService;
import jp.neec.aitutor.conversation.ConversationTurn;
import jp.neec.aitutor.conversation.Stage;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** 単元の学習を評価する。評価できるのは確認の段階以降。評価すると段階は振り返り（DONE）になる */
@Service
public class EvaluationService {

    /** フィードバックの参考に渡す相談の最大数 */
    static final int CONSULTATION_LIMIT = 10;

    private final ConversationService conversations;
    private final RubricRepository rubrics;
    private final EvaluationRepository evaluations;
    private final Grader grader;

    public EvaluationService(ConversationService conversations, RubricRepository rubrics,
                             EvaluationRepository evaluations, Grader grader) {
        this.conversations = conversations;
        this.rubrics = rubrics;
        this.evaluations = evaluations;
        this.grader = grader;
    }

    public Evaluation evaluate(Long conversationId, Long userId) {
        Conversation c = conversations.get(conversationId, userId);
        if (c.getStage() != Stage.CHECK && c.getStage() != Stage.DONE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "評価できるのは確認の段階からです");
        }
        Rubric rubric = rubric(c);
        List<ConversationTurn> turns = conversations.turns(conversationId, userId);
        if (turns.stream().noneMatch(t -> t.getRole() == ConversationTurn.Role.USER)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "評価できる回答がまだありません");
        }
        List<ConversationTurn> consultations = conversations.consultations(userId, CONSULTATION_LIMIT).reversed();
        Grader.Result r = grader.grade(rubric, turns, consultations);
        long id = evaluations.insert(new Evaluation(null, conversationId, rubric.id(), rubric.version(), r.model(),
                r.feedback(), r.feedbackTurnIds(), r.inputTokens(), r.outputTokens(), null, r.items()));
        conversations.moveTo(conversationId, userId, Stage.DONE);
        return evaluations.findByConversation(conversationId).stream().filter(e -> e.id() == id).findFirst().orElseThrow();
    }

    public List<Evaluation> list(Long conversationId, Long userId) {
        conversations.get(conversationId, userId);
        return evaluations.findByConversation(conversationId);
    }

    public Rubric rubricOf(Long conversationId, Long userId) {
        return rubric(conversations.get(conversationId, userId));
    }

    private Rubric rubric(Conversation c) {
        if (c.getRubricId() == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "単元の学習ではありません");
        return rubrics.findById(c.getRubricId()).orElseThrow();
    }
}
