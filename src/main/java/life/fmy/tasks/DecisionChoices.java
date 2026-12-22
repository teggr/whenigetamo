package life.fmy.tasks;

import java.util.*;

/** Decision interaction policy, including compatibility with earlier free-text questions. */
final class DecisionChoices {
  private DecisionChoices() {}

  static List<Map<String, Object>> forQuestion(String question, List<String> supplied) {
    String q = question.trim().toLowerCase(Locale.ROOT);
    boolean planning =
        q.startsWith("would you like")
            || q.startsWith("do you want")
            || q.startsWith("should we")
            || q.startsWith("shall we");
    String first = q.substring(0, (q + " ").indexOf(' '));
    boolean yesNo =
        " am are is was were do does did can could will would shall should may might has have had "
                .contains(" " + first + " ")
            && !q.contains(" or ");
    var labels = supplied.isEmpty() && yesNo ? List.of("Yes", "No") : supplied;
    return labels.stream()
        .map(
            label -> {
              String a = label.trim().toLowerCase(Locale.ROOT);
              return Map.<String, Object>of(
                  "label",
                  label,
                  "needsStartCheck",
                  planning
                      && !a.startsWith("no")
                      && !a.startsWith("wait")
                      && !a.contains("already"));
            })
        .toList();
  }
}
