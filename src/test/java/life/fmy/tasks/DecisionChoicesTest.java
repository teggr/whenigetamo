package life.fmy.tasks;

import static org.assertj.core.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class DecisionChoicesTest {
  @Test
  void preservesSuppliedChoicesAndChecksStartingOnlyForPlans() {
    var choices =
        DecisionChoices.forQuestion(
            "Would you like to call?", List.of("Yes", "No", "Already called", "Wait until Friday"));
    assertThat(choices)
        .extracting(c -> c.get("needsStartCheck"))
        .containsExactly(true, false, false, false);
  }

  @Test
  void earlierYesNoQuestionsGetChoicesAndOpenQuestionsStayWritten() {
    assertThat(DecisionChoices.forQuestion("Can you attend?", List.of()))
        .extracting(c -> c.get("label"))
        .containsExactly("Yes", "No");
    assertThat(DecisionChoices.forQuestion("Which museum?", List.of())).isEmpty();
    assertThat(DecisionChoices.forQuestion("Would you like York or Leeds?", List.of())).isEmpty();
  }
}
