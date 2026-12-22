package life.fmy.suggestions;

/** Model provider boundary; implementations have no task persistence access. */
public interface SuggestionGenerator {
  boolean available();

  Suggestions.Proposed generate(String payload);
}
