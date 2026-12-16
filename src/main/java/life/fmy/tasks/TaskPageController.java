package life.fmy.tasks;

import static j2html.TagCreator.*;
import static life.fmy.platform.web.PilotPage.*;

import io.github.wimdeblauwe.htmx.spring.boot.mvc.HtmxRequest;
import io.github.wimdeblauwe.htmx.spring.boot.mvc.HxRequest;
import java.util.*;
import life.fmy.shared.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.View;

@Controller
@RequestMapping(value = "/tasks", produces = "text/html")
class TaskPageController {
  private final Tasks tasks;
  private final TaskQueries queries;

  TaskPageController(Tasks tasks, TaskQueries queries) {
    this.tasks = tasks;
    this.queries = queries;
  }

  @GetMapping("/new")
  @ResponseBody
  String capture(CsrfToken csrf) {
    return page(
        "Add task",
        back(),
        h1("Add task"),
        post("/tasks", csrf)
            .with(
                label(
                    text("What would you like to do?"),
                    textarea()
                        .withName("text")
                        .attr("rows", "3")
                        .attr("maxlength", "32000")
                        .isRequired()
                        .attr("autofocus")),
                button("Add task")));
  }

  @PostMapping
  View create(HtmxRequest hx, @RequestParam String key, @RequestParam String text) {
    return redirect(hx, "/tasks/" + tasks.create(key, text));
  }

  @Transactional(readOnly = true)
  @GetMapping("/{id}")
  @ResponseBody
  String show(
      @PathVariable long id, @RequestParam(defaultValue = "overview") String tab, CsrfToken csrf) {
    return view(id, csrf).detail(tab);
  }

  @HxRequest
  @Transactional(readOnly = true)
  @GetMapping("/{id}/decision")
  ResponseEntity<String> decision(@PathVariable long id, @RequestParam int rev, CsrfToken csrf) {
    var view = view(id, csrf);
    if (view.revision() != rev) return ResponseEntity.ok().header("HX-Refresh", "true").build();
    return ResponseEntity.ok(view.decision().render());
  }

  private TaskDetailView view(long id, CsrfToken csrf) {
    var task = queries.detail(id);
    return new TaskDetailView(task, tasks.actions(id, task), csrf, tasks.aiEnabled());
  }

  @PostMapping("/{id}/{command}")
  View change(
      HtmxRequest hx,
      @PathVariable long id,
      @PathVariable String command,
      @RequestParam int rev,
      @RequestParam String key,
      @RequestParam Map<String, String> fields) {
    var values = new TreeMap<String, String>();
    for (String name : List.of("text", "query", "feedback", "private", "owner", "day"))
      if (fields.containsKey(name)) values.put(name, fields.get(name));
    if (command.startsWith("answer-") && fields.containsKey("help"))
      values.put("text", "I need help first: " + Input.required(values, "text"));
    var parts = new ArrayList<>(List.of("form", "" + id, "" + rev, command));
    values.forEach(
        (name, value) -> {
          parts.add(name);
          parts.add(value);
        });
    tasks.change(
        id, rev, command, values, key, CommandFingerprint.digest(parts.toArray(String[]::new)));
    return redirect(
        hx,
        command.equals("delete")
            ? "/"
            : "/tasks/" + id + (command.equals("note") ? "?tab=attachments" : ""));
  }
}
