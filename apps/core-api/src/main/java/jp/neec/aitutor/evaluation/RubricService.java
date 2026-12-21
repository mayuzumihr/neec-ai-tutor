package jp.neec.aitutor.evaluation;

import jp.neec.aitutor.conversation.UnitSnapshot;
import org.springframework.stereotype.Service;

/** 学習者 × 単元の評価基準を用意する。学習目標が同じなら最新版を使い回し、変わっていれば新しい版を作る */
@Service
public class RubricService {

    private final RubricRepository rubrics;
    private final RubricDrafter drafter;

    public RubricService(RubricRepository rubrics, RubricDrafter drafter) {
        this.rubrics = rubrics;
        this.drafter = drafter;
    }

    public Rubric ensure(long userId, UnitSnapshot unit) {
        if (unit.unitId() != null) {
            var latest = rubrics.latest(userId, unit.unitId());
            if (latest.isPresent() && latest.get().objectives().equals(unit.objectives())) return latest.get();
        }
        RubricDrafter.Result draft = drafter.draft(unit);
        return rubrics.insertNextVersion(userId, unit.unitId(), unit.title(), draft.criteria(), Rubric.MAX_LEVEL,
                draft.model());
    }
}
