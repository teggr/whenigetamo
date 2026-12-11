package life.fmy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import org.springframework.hateoas.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value = "/api", produces = MediaTypes.HAL_FORMS_JSON_VALUE)
public class Api {
  final Tasks tasks;
  final ObjectMapper json;
  final boolean ai;

  Api(Tasks tasks, ObjectMapper json, org.springframework.core.env.Environment env) {
    this.tasks = tasks;
    this.json = json;
    this.ai = "openai".equals(env.getProperty("spring.ai.model.chat"));
  }

  static String digest(String... strings) {
    try {
      var md = MessageDigest.getInstance("SHA-256");
      for (String s : strings) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        md.update(java.nio.ByteBuffer.allocate(4).putInt(b.length).array());
        md.update(b);
      }
      return HexFormat.of().formatHex(md.digest());
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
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
    LocalDate today = LocalDate.now(tasks.clock());
    var rows = new ArrayList<Map<String, Object>>();
    for (var task :
        tasks.jdbc().queryForList("select * from task where state<>'deleted' order by id")) {
      long id = ((Number) task.get("id")).longValue();
      var items =
          tasks.items(id).stream().filter(i -> ((Number) i.get("done")).intValue() == 0).toList();
      var dates = new TreeSet<String>();
      var datesLabel = new ArrayList<String>();
      var waits = new ArrayList<String>();
      String firstAction = null,
          firstDue = null,
          sortFollow = null,
          sortAction = (String) task.get("deadline");
      if (sortAction != null) {
        dates.add(sortAction);
        datesLabel.add("External deadline · " + sortAction);
      }
      String firstWait = null;
      for (var i : items) {
        String day = (String) i.get("day"),
            owner = (String) i.get("owner"),
            text = (String) i.get("text");
        if (day != null) {
          dates.add(day);
          datesLabel.add((owner.isEmpty() ? "Suggested date" : "Follow-up") + " · " + day);
        }
        if (!owner.isEmpty()) {
          String waiting = owner + " · " + text;
          waits.add(waiting);
          if (firstWait == null) firstWait = waiting;
          if (day != null && (sortFollow == null || day.compareTo(sortFollow) < 0)) {
            sortFollow = day;
            if (day.compareTo(today.toString()) <= 0) firstDue = "Follow up with " + waiting;
          }
        } else {
          if (firstAction == null || Objects.equals(i.get("id"), task.get("next_item")))
            firstAction = text;
          if (day != null && (sortAction == null || day.compareTo(sortAction) < 0))
            sortAction = day;
        }
      }
      var p = tasks.proposal(id, tasks.revision(task));
      boolean closed = !"open".equals(task.get("state"));
      int rank = 1;
      if (closed) rank = 3;
      else if (firstDue != null) rank = 0;
      else if (firstAction == null && firstWait != null && sortAction == null) rank = 2;
      String researchState = Objects.toString(tasks.research().latest(id).get("status"), "");
      if (!closed && firstDue == null && researchState.equals("waiting")) rank = 2;
      if (!closed && researchState.equals("review") && rank == 2) rank = 1;
      if (rank == 1 && dates.isEmpty()) {
        dates.add(today.toString());
        datesLabel.add("Suggested today · " + today);
      }
      String next = "Choose a next step";
      if (closed) next = "Goal " + task.get("state");
      else if (firstDue != null) next = firstDue;
      else if ("ready".equals(p.get("status"))) next = (String) p.get("action");
      else if (firstAction != null) next = firstAction;
      else if (firstWait != null) next = "Waiting on " + firstWait;
      if (!closed && firstDue == null) {
        if (researchState.equals("waiting"))
          next = "Waiting for the assistant · Researching this step";
        if (researchState.equals("review")) next = "Ready for your review · Choose a result";
        if (researchState.equals("failed")) next = "Research needs attention";
        if (researchState.equals("empty")) next = "No sourced results · Refine search";
      }
      task.put("suggestionPending", ai && !closed && "queued".equals(p.get("status")));
      task.put("researchState", researchState);
      task.put("next", next);
      task.put("handoffs", waits);
      task.put("dateLabels", datesLabel);
      task.put("dates", dates);
      task.put("rank", rank);
      task.put(
          "sortDay",
          Objects.toString(rank == 0 || rank == 2 ? sortFollow : sortAction, "9999-12-31"));
      task.put("_links", Map.of("self", link(url(id))));
      rows.add(task);
    }
    rows.sort(
        Comparator.<Map<String, Object>, Integer>comparing(r -> (Integer) r.get("rank"))
            .thenComparing(r -> (String) r.get("sortDay"))
            .thenComparingLong(r -> ((Number) r.get("id")).longValue()));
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
    var task = tasks.task(id);
    int rev = tasks.revision(task);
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
    var items = tasks.items(id);
    items.forEach(item -> item.put("answers", item.get("answers").toString().lines().toList()));
    task.put("items", items);
    var search = new LinkedHashMap<>(tasks.research().latest(id));
    if (Set.of("review", "chosen").contains(Objects.toString(search.get("status"), "")))
      search.put("options", tasks.research().options(search.get("id")));
    task.put("stepSearch", search);
    task.put(
        "history",
        tasks
            .jdbc()
            .queryForList("select at,event from history where task=? order by id desc", id));
    task.put(
        "evidence",
        tasks
            .jdbc()
            .queryForList(
                "select id,case when file is null then text else filename end as label,private from"
                    + " evidence where task=? order by id",
                id));
    var suggestion = new LinkedHashMap<>(tasks.proposal(id, rev));
    suggestion.put("answers", Objects.toString(suggestion.get("answers"), "").lines().toList());
    task.put("suggestion", suggestion);
    if (forms.containsKey("research")) {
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
    task.put("aiEnabled", ai);
    task.put(
        "reviews",
        tasks
            .jdbc()
            .queryForList(
                "select revision,action,reason,correction,feedback,status from proposal where"
                    + " task=? and status in ('accept','edit','dismiss') order by revision desc",
                id));
    return task;
  }

  @Transactional
  @PostMapping("/tasks")
  public Object create(
      @RequestBody Map<String, String> body, @RequestHeader("Idempotency-Key") String key) {
    return detail(tasks.create(key, Tasks.required(body, "text")));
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
      throw Tasks.bad("Invalid revision");
    }
    String hash = digest(url(id), cmd, tag, json.writeValueAsString(new TreeMap<>(body)));
    tasks.change(id, rev, cmd, body, key, hash);
    return cmd.equals("delete") ? list() : detail(id);
  }
}
