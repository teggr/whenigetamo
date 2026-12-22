package life.fmy.feedback;

import java.time.Clock;
import java.util.*;
import life.fmy.shared.*;
import life.fmy.tasks.SuggestionQueue;
import org.springframework.stereotype.Service;

@Service
class Feedback {
  private final FeedbackStore store;
  private final SuggestionQueue suggestions;
  private final Clock clock;

  Feedback(FeedbackStore store, SuggestionQueue suggestions, Clock clock) {
    this.store = store;
    this.suggestions = suggestions;
    this.clock = clock;
  }

  List<Map<String, Object>> observations() {
    return store.observations();
  }

  List<Map<String, Object>> reviews() {
    return suggestions.reviews();
  }

  void record(UUID key, String kind, String text) {
    if (!Set.of(
            "Forgot to open the app", "Missed a capture", "Priority felt wrong", "Other feedback")
        .contains(kind)) throw ApplicationError.bad("Unknown observation");
    store.record(
        key.toString(),
        clock.instant().toString(),
        kind,
        Input.required(Map.of("text", text), "text"));
  }
}
