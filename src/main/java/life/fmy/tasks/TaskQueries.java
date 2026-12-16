package life.fmy.tasks;

import java.util.*;
import life.fmy.attention.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only API for other capabilities. Persistence rows stay behind this boundary. */
@Service
@Transactional(readOnly = true)
public class TaskQueries implements AttentionSource {
  private final Tasks tasks;

  public TaskQueries(Tasks tasks) {
    this.tasks = tasks;
  }

  public record Header(long id, int revision, String original, String state) {}

  public Header header(long id) {
    var t = tasks.task(id);
    return new Header(id, tasks.revision(t), (String) t.get("original"), (String) t.get("state"));
  }

  public List<TaskSnapshot> attention() {
    return tasks.store().all().stream()
        .map(
            t -> {
              long id = ((Number) t.get("id")).longValue();
              var p = tasks.proposal(id, tasks.revision(t));
              var steps =
                  tasks.items(id).stream()
                      .map(
                          i ->
                              new TaskSnapshot.Step(
                                  ((Number) i.get("id")).longValue(),
                                  (String) i.get("text"),
                                  (String) i.get("owner"),
                                  (String) i.get("day"),
                                  ((Number) i.get("done")).intValue() != 0))
                      .toList();
              return new TaskSnapshot(
                  id,
                  tasks.revision(t),
                  (String) t.get("original"),
                  (String) t.get("goal"),
                  (String) t.get("state"),
                  (String) t.get("deadline"),
                  t.get("next_item") == null ? null : ((Number) t.get("next_item")).longValue(),
                  steps,
                  Objects.toString(p.get("status"), ""),
                  (String) p.get("action"),
                  Objects.toString(tasks.research().latest(id).get("status"), ""));
            })
        .toList();
  }

  Map<String, Object> detail(long id) {
    var task = tasks.task(id);
    task.put("history", tasks.store().history(id));
    task.put("evidence", tasks.store().evidence(id));
    task.put("reviews", tasks.store().reviews(id));
    int rev = tasks.revision(task);
    var items = tasks.items(id);
    items.forEach(
        item -> {
          var answers = item.get("answers").toString().lines().toList();
          item.put("answers", answers);
          item.put(
              "answerChoices", DecisionChoices.forQuestion((String) item.get("text"), answers));
        });
    task.put("items", items);
    var search = new LinkedHashMap<>(tasks.research().latest(id));
    if (Set.of("review", "chosen").contains(Objects.toString(search.get("status"), "")))
      search.put("options", tasks.research().options(search.get("id")));
    task.put("stepSearch", search);
    var suggestion = new LinkedHashMap<>(tasks.proposal(id, rev));
    suggestion.put("answers", Objects.toString(suggestion.get("answers"), "").lines().toList());
    task.put("suggestion", suggestion);
    if (tasks.actions(id, task).keySet().stream().anyMatch(k -> k.startsWith("research-"))) {
      var current =
          items.stream()
              .filter(i -> "".equals(i.get("owner")) && ((Number) i.get("done")).intValue() == 0)
              .toList();
      var step =
          current.stream()
              .filter(i -> Objects.equals(i.get("id"), task.get("next_item")))
              .findFirst()
              .orElse(current.isEmpty() ? Map.of() : current.get(0));
      task.put(
          "researchQuery",
          search.containsKey("query")
              ? search.get("query")
              : "ready".equals(suggestion.get("status"))
                  ? suggestion.get("research_query")
                  : step.get("research_query"));
    }
    return task;
  }
}
