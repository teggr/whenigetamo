package life.fmy;

import static life.fmy.Documents.*;

import java.util.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

@Controller
@RequestMapping("/review")
class Review {
  final Tasks tasks;

  Review(Tasks tasks) {
    this.tasks = tasks;
  }

  @GetMapping(produces = "text/html")
  @ResponseBody
  String page(CsrfToken csrf) {
    var html =
        new StringBuilder(
            "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,"
                + " initial-scale=1'><title>Pilot"
                + " feedback</title><style>body{max-width:44rem;margin:2rem auto;padding:0"
                + " 1rem;font:1rem/1.6"
                + " system-ui;color:#163c2c}label,textarea{display:block;margin:.5rem"
                + " 0}textarea{width:100%}article{border-top:1px solid #ccc}</style><a"
                + " href='/'>Back to tasks</a><h1>Pilot feedback</h1><form method=post>");
    html.append(hidden(csrf.getParameterName(), csrf.getToken()))
        .append(hidden("key", UUID.randomUUID()));
    html.append(
        "<label>What happened? <select name=kind><option>Forgot to open the"
            + " app</option><option>Missed a capture</option><option>Priority felt"
            + " wrong</option><option>Other"
            + " feedback</option></select></label><label>Details<textarea required maxlength=32000"
            + " rows=3 name=text></textarea></label><button>Save"
            + " feedback</button></form><h2>Observations</h2>");
    for (var r : tasks.jdbc().queryForList("select * from observation order by at desc"))
      html.append(
          "<article><b>"
              + esc(r.get("kind"))
              + "</b> · "
              + esc(r.get("at"))
              + "<p>"
              + esc(r.get("text"))
              + "</p></article>");
    html.append("<h2>Suggestion reviews</h2>");
    for (var r :
        tasks
            .jdbc()
            .queryForList(
                "select t.goal,p.* from proposal p join task t on t.id=p.task where p.status in"
                    + " ('accept','edit','dismiss') order by t.id,p.revision desc")) {
      html.append(
          "<article><h3>"
              + esc(r.get("goal"))
              + "</h3><p>"
              + esc(r.get("action"))
              + "</p><p>"
              + esc(r.get("reason"))
              + "</p><p>Revision "
              + esc(r.get("revision"))
              + " · "
              + esc(r.get("status"))
              + " · "
              + esc(r.get("correction"))
              + "</p><p>"
              + esc(r.get("feedback"))
              + "</p></article>");
    }
    return html.toString();
  }

  @PostMapping
  String add(@RequestParam UUID key, @RequestParam String kind, @RequestParam String text) {
    if (!Set.of(
            "Forgot to open the app", "Missed a capture", "Priority felt wrong", "Other feedback")
        .contains(kind)) throw Tasks.bad("Unknown observation");
    tasks
        .jdbc()
        .update(
            "insert into observation values(?,?,?,?) on conflict(key) do nothing",
            key.toString(),
            tasks.clock().instant().toString(),
            kind,
            Tasks.required(Map.of("text", text), "text"));
    return "redirect:/review";
  }
}
