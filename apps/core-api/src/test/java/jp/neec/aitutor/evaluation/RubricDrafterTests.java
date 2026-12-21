package jp.neec.aitutor.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class RubricDrafterTests {

    @Test
    void keepsObjectivesAndFillsMissingOrInvalidLevelsWithGeneric() {
        var draft = new RubricDrafter.Draft(List.of(
                new RubricDrafter.DraftCriterion(0, List.of("a0", "a1", "a2", "a3")),
                new RubricDrafter.DraftCriterion(1, List.of("短すぎる")),
                new RubricDrafter.DraftCriterion(5, List.of("x", "x", "x", "x"))));
        var criteria = RubricDrafter.assemble(List.of("目標A", "目標B", "目標C"), draft);

        assertThat(criteria).extracting(Rubric.Criterion::id).containsExactly("c1", "c2", "c3");
        assertThat(criteria).extracting(Rubric.Criterion::objective).containsExactly("目標A", "目標B", "目標C");
        assertThat(criteria.get(0).levels()).extracting(Rubric.Level::description).containsExactly("a0", "a1", "a2", "a3");
        assertThat(criteria.get(1).levels()).extracting(Rubric.Level::description).isEqualTo(RubricDrafter.GENERIC);
        assertThat(criteria.get(2).levels()).extracting(Rubric.Level::description).isEqualTo(RubricDrafter.GENERIC);
    }

    @Test
    void failedDraftUsesGenericForAll() {
        var criteria = RubricDrafter.assemble(List.of("目標A"), null);
        assertThat(criteria.getFirst().levels()).extracting(Rubric.Level::level).containsExactly(0, 1, 2, 3);
    }
}
