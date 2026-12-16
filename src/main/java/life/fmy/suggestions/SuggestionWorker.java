package life.fmy.suggestions;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
final class SuggestionWorker {
  private final Suggestions suggestions;

  SuggestionWorker(Suggestions suggestions) {
    this.suggestions = suggestions;
  }

  @Scheduled(fixedDelayString = "${fmy.suggestion-delay:5000}")
  void poll() {
    suggestions.poll();
  }
}
