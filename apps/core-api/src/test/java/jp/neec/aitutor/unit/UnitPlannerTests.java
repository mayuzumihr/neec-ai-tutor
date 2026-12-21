package jp.neec.aitutor.unit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import jp.neec.aitutor.unit.UnitPlanner.PlannedUnit;
import org.junit.jupiter.api.Test;

/** LLM が返す範囲の補正（重なり・抜け・範囲外・順不同） */
class UnitPlannerTests {

    private static PlannedUnit u(String title, int from, int to) {
        return new PlannedUnit(title, "概要", List.of("目標"), from, to);
    }

    private static List<int[]> ranges(List<PlannedUnit> units) {
        return units.stream().map(x -> new int[] {x.chunkFrom(), x.chunkTo()}).toList();
    }

    @Test
    void keepsValidPlan() {
        var out = UnitPlanner.normalize(List.of(u("A", 0, 3), u("B", 4, 7), u("C", 8, 9)), 10);
        assertThat(ranges(out)).containsExactly(new int[] {0, 3}, new int[] {4, 7}, new int[] {8, 9});
    }

    @Test
    void fixesGapsOverlapsAndCoversWholeMaterial() {
        // 先頭の抜け（1 から）、重なり（3 と 2）、末尾の抜け（8 まで）
        var out = UnitPlanner.normalize(List.of(u("A", 1, 3), u("B", 2, 5), u("C", 6, 8)), 10);
        assertThat(ranges(out)).containsExactly(new int[] {0, 1}, new int[] {2, 5}, new int[] {6, 9});
    }

    @Test
    void sortsByStartAndClampsOutOfRange() {
        var out = UnitPlanner.normalize(List.of(u("B", 5, 99), u("A", -3, 4)), 8);
        assertThat(out).extracting(PlannedUnit::title).containsExactly("A", "B");
        assertThat(ranges(out)).containsExactly(new int[] {0, 4}, new int[] {5, 7});
    }

    @Test
    void dropsUnitsSwallowedByPreviousAndBlankTitles() {
        var out = UnitPlanner.normalize(List.of(u("A", 0, 5), u("B", 0, 2), u(" ", 3, 4), u("C", 6, 9)), 10);
        assertThat(out).extracting(PlannedUnit::title).containsExactly("A", "C");
        assertThat(ranges(out)).containsExactly(new int[] {0, 5}, new int[] {6, 9});
    }

    @Test
    void emptyPlanStaysEmpty() {
        assertThat(UnitPlanner.normalize(List.of(), 5)).isEmpty();
        assertThat(UnitPlanner.normalize(null, 5)).isEmpty();
    }
}
