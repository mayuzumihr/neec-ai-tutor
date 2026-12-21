package jp.neec.aitutor.study;

import jp.neec.aitutor.conversation.Conversation;
import jp.neec.aitutor.conversation.ConversationService;
import jp.neec.aitutor.conversation.UnitSnapshot;
import jp.neec.aitutor.evaluation.Rubric;
import jp.neec.aitutor.evaluation.RubricService;
import jp.neec.aitutor.material.MaterialRepository;
import jp.neec.aitutor.unit.Unit;
import jp.neec.aitutor.unit.UnitRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** 単元の学習を始める: 単元を写し、評価基準を確定してから、段階「提示」の会話を作る */
@Service
public class StudyService {

    private final UnitRepository units;
    private final MaterialRepository materials;
    private final RubricService rubrics;
    private final ConversationService conversations;

    public StudyService(UnitRepository units, MaterialRepository materials, RubricService rubrics,
                        ConversationService conversations) {
        this.units = units;
        this.materials = materials;
        this.rubrics = rubrics;
        this.conversations = conversations;
    }

    public Conversation start(Long unitId, Long userId) {
        Unit u = units.findOwned(unitId, userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String filename = materials.findByIdAndUserId(u.materialId(), userId)
                .map(m -> m.getFilename()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        UnitSnapshot snapshot = new UnitSnapshot(u.id(), u.materialId(), filename, u.title(), u.summary(),
                u.objectives(), u.chunkFrom(), u.chunkTo());
        Rubric rubric = rubrics.ensure(userId, snapshot);
        return conversations.createForUnit(userId, snapshot, rubric.id());
    }
}
