package life.fmy.attention;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;

class AttentionPolicyTest {
  private final LocalDate today = LocalDate.of(2026, 12, 16);

  private TaskSnapshot task(long id, String state, String research, TaskSnapshot.Step... steps) {
    return new TaskSnapshot(
        id,
        1,
        "Original " + id,
        "Goal",
        state,
        null,
        null,
        List.of(steps),
        "queued",
        null,
        research);
  }

  private TaskSnapshot.Step action(long id, String owner, String day) {
    return new TaskSnapshot.Step(id, "Step " + id, owner, day, false);
  }

  @Test
  void dueHandoffsThenActionableThenWaitingThenClosedWithStableTies() {
    var rows =
        AttentionPolicy.rank(
            List.of(
                task(9, "open", "", action(1, "", "2026-12-20")),
                task(7, "open", "", action(1, "Engineer", "2026-12-17")),
                task(4, "achieved", "", action(1, "Engineer", "2026-12-01")),
                task(3, "open", "", action(1, "", "2026-12-20")),
                task(8, "open", "", action(1, "Builder", "2026-12-15"))),
            today,
            false);
    assertThat(rows).extracting(r -> r.get("id")).containsExactly(8L, 3L, 9L, 7L, 4L);
    assertThat(rows).extracting(r -> r.get("rank")).containsExactly(0, 1, 1, 2, 3);
  }

  @Test
  void researchWaitingYieldsToDueHandoffsAndReviewReturnsToActionable() {
    var rows =
        AttentionPolicy.rank(
            List.of(
                task(1, "open", "waiting", action(1, "", "")),
                task(2, "open", "waiting", action(2, "Engineer", "2026-12-15")),
                task(3, "open", "review", action(3, "Engineer", "2026-12-20"))),
            today,
            true);
    assertThat(rows).extracting(r -> r.get("rank")).containsExactly(0, 1, 2);
    assertThat(rows.get(1).get("next")).isEqualTo("Ready for your review · Choose a result");
  }

  @Test
  void undatedActionIsSuggestedTodayAndDesignatedStepLeads() {
    var t =
        new TaskSnapshot(
            1,
            2,
            "Original",
            "Goal",
            "open",
            null,
            2L,
            List.of(action(1, "", null), action(2, "", null)),
            "queued",
            null,
            "");
    var row = AttentionPolicy.rank(List.of(t), today, true).get(0);
    assertThat(row).containsEntry("next", "Step 2").containsEntry("suggestionPending", true);
    assertThat(row.get("dates")).isEqualTo(Set.of(today.toString()));
    assertThat(row.get("dateLabels")).isEqualTo(List.of("Suggested today · " + today));
  }
}
