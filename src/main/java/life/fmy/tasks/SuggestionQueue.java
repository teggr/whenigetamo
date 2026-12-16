package life.fmy.tasks;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Narrow API for generating proposals; the task feature owns their revision lifecycle. */
@Service
public class SuggestionQueue {
  public record Evidence(int id, String text) {}

  public record Step(String text, String owner, String day, boolean done, boolean answered) {}

  public record Pending(
      long id,
      int revision,
      String goal,
      String deadline,
      List<Step> items,
      List<Evidence> evidence) {}

  private final Tasks tasks;

  public SuggestionQueue(Tasks tasks) {
    this.tasks = tasks;
  }

  @Transactional(readOnly = true)
  public Pending next() {
    var rows = tasks.store().nextSuggestion();
    if (rows.isEmpty()) return null;
    var t = rows.get(0);
    long id = ((Number) t.get("id")).longValue();
    var steps =
        tasks.items(id).stream()
            .map(
                i ->
                    new Step(
                        (String) i.get("text"),
                        (String) i.get("owner"),
                        (String) i.get("day"),
                        ((Number) i.get("done")).intValue() == 1,
                        i.get("answer_evidence") != null))
            .toList();
    var evidence =
        tasks.store().publicEvidence(id).stream()
            .map(e -> new Evidence(((Number) e.get("id")).intValue(), (String) e.get("text")))
            .toList();
    return new Pending(
        id, tasks.revision(t), (String) t.get("goal"), (String) t.get("deadline"), steps, evidence);
  }

  @Transactional
  public void publish(
      long id, int rev, String action, String reason, String refs, String answers, String query) {
    if (tasks.store().publishSuggestion(id, rev, action, reason, refs, answers, query) == 1)
      tasks.research().cancel(id);
  }

  @Transactional
  public void fail(long id, int rev) {
    tasks.store().failSuggestion(id, rev);
  }

  @Transactional(readOnly = true)
  public List<Map<String, Object>> reviews() {
    return tasks.store().allReviews();
  }
}
