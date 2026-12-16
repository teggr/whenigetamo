package life.fmy.tasks;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.hateoas.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value = "/api", produces = MediaTypes.HAL_FORMS_JSON_VALUE)
class TaskController {
  final Tasks tasks;
  final ObjectMapper json;
  final TaskQueries queries;
  final life.fmy.attention.AttentionQuery attention;
  final boolean ai;

  public TaskController(
      Tasks tasks,
      TaskQueries queries,
      life.fmy.attention.AttentionQuery attention,
      ObjectMapper json) {
    this.tasks = tasks;
    this.queries = queries;
    this.attention = attention;
    this.json = json;
    this.ai = tasks.aiEnabled();
  }

  static Map<String, String> link(String url) {
    return Map.of("href", Link.of(url).getHref());
  }

  static String url(long id) {
    return "/api/tasks/" + id;
  }

  static Map<String, Object> form(String target, Tasks.Action action) {
    var fields = new ArrayList<Map<String, Object>>();
    for (String f : action.fields()) {
      fields.add(
          Map.of(
              "name",
              f,
              "prompt",
              switch (f) {
                case "text" ->
                    switch (action.title()) {
                      case "Add task" -> "What would you like to do?";
                      case "Edit goal" -> "Goal";
                      case "Add a note" -> "Note";
                      case "Answer question" -> "Your answer";
                      case "Record decision" -> "What did you decide?";
                      case "Record a handoff" -> "What are you waiting for?";
                      default -> "Next action";
                    };
                case "query" -> "Search question";
                case "owner" -> "Who are you waiting on?";
                case "day" -> "Date (YYYY-MM-DD, optional)";
                case "private" -> "Keep private from AI";
                case "feedback" -> "What did it miss? (optional)";
                default -> f;
              },
              "required",
              Set.of("text", "owner", "query").contains(f),
              "type",
              switch (f) {
                case "private" -> "checkbox";
                case "day" -> "date";
                default -> "text";
              }));
    }
    return Map.of(
        "title",
        action.title(),
        "target",
        target,
        "method",
        "POST",
        "contentType",
        "application/json",
        "properties",
        fields);
  }

  @GetMapping
  public Map<String, Object> root(CsrfToken csrf) {
    return Map.of(
        "_links",
        Map.of("self", link("/api"), "tasks", link("/api/tasks")),
        "csrfHeader",
        csrf.getHeaderName(),
        "csrfToken",
        csrf.getToken());
  }

  @Transactional(readOnly = true)
  @GetMapping("/tasks")
  public Map<String, Object> list() {
    var feed = attention.list(ai);
    var today = feed.today();
    var rows = feed.tasks();
    rows.forEach(
        row -> row.remove("timing")); // HAL clients use the original dateLabels projection.
    rows.forEach(
        task ->
            task.put("_links", Map.of("self", link(url(((Number) task.get("id")).longValue())))));
    return Map.of(
        "today",
        today.toString(),
        "_embedded",
        Map.of("tasks", rows),
        "_links",
        Map.of("self", link("/api/tasks"), "review", link("/review")),
        "_templates",
        Map.of("capture", form("/api/tasks", new Tasks.Action("Add task", "text"))));
  }

  @Transactional(readOnly = true)
  @GetMapping("/tasks/{id}")
  public Map<String, Object> detail(@PathVariable long id) {
    var task = queries.detail(id);
    var forms = new LinkedHashMap<String, Object>();
    tasks
        .actions(id, task)
        .forEach(
            (k, a) ->
                forms.put(k.startsWith("research-") ? "research" : k, form(url(id) + "/" + k, a)));
    var links = new LinkedHashMap<String, Object>();
    links.put("self", link(url(id)));
    links.put("tasks", link("/api/tasks"));
    links.put("documents", link("/documents/" + id));
    task.put("_templates", forms);
    task.put("_links", links);
    task.put("aiEnabled", ai);
    return task;
  }

  @Transactional
  @PostMapping("/tasks")
  public Object create(
      @RequestBody Map<String, String> body, @RequestHeader("Idempotency-Key") String key) {
    return detail(tasks.create(key, life.fmy.shared.Input.required(body, "text")));
  }

  @Transactional
  @PostMapping("/tasks/{id}/{cmd}")
  public Object update(
      @PathVariable long id,
      @PathVariable String cmd,
      @RequestHeader("If-Match") String tag,
      @RequestHeader("Idempotency-Key") String key,
      @RequestBody Map<String, String> body)
      throws Exception {
    int rev;
    try {
      rev = Integer.parseInt(tag.replace("\"", ""));
    } catch (NumberFormatException e) {
      throw life.fmy.shared.ApplicationError.bad("Invalid revision");
    }
    String hash =
        life.fmy.shared.CommandFingerprint.digest(
            url(id), cmd, tag, json.writeValueAsString(new TreeMap<>(body)));
    tasks.change(id, rev, cmd, body, key, hash);
    return cmd.equals("delete") ? list() : detail(id);
  }
}
