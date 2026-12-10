package life.fmy;

import static org.springframework.http.HttpStatus.*;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Tasks {
  final JdbcTemplate db;
  final Clock clock;
  final ResearchJobs research;

  @org.springframework.beans.factory.annotation.Value("${spring.ai.model.chat:none}")
  String chatProvider;

  Tasks(JdbcTemplate db, Clock clock) {
    this.db = db;
    this.research = new ResearchJobs(db);
    this.clock = clock;
  }

  ResearchJobs research() {
    return research;
  }

  JdbcTemplate jdbc() {
    return db;
  }

  Clock clock() {
    return clock;
  }

  static String value(Map<String, String> input, String key) {
    String v = input.getOrDefault(key, "");
    if (v == null || v.length() > 32000) throw bad("Invalid " + key);
    return v.strip();
  }

  static String required(Map<String, String> input, String key) {
    String v = value(input, key);
    if (v.isEmpty()) throw bad("Enter " + key);
    return v;
  }

  static ResponseStatusException bad(String message) {
    return new ResponseStatusException(BAD_REQUEST, message);
  }

  static ResponseStatusException conflict() {
    return new ResponseStatusException(
        CONFLICT, "Task changed. Refresh to see the latest version.");
  }

  static String date(Map<String, String> input, String key) {
    String v = value(input, key);
    if (v.isEmpty()) return null;
    try {
      return LocalDate.parse(v).toString();
    } catch (DateTimeException e) {
      throw bad("Use YYYY-MM-DD");
    }
  }

  Map<String, Object> task(long id) {
    var rows = db.queryForList("select * from task where id=? and state<>'deleted'", id);
    if (rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
    return rows.get(0);
  }

  int revision(Map<String, Object> task) {
    return ((Number) task.get("revision")).intValue();
  }

  List<Map<String, Object>> items(long id) {
    return db.queryForList(
        "select i.*, substr(e.text, length(i.text)+4) as recorded_answer from item i"
            + " left join evidence e on e.id=i.answer_evidence where i.task=? order by i.done,i.id",
        id);
  }

  Map<String, Object> proposal(long id, int revision) {
    return db
        .queryForList("select * from proposal where task=? and revision=?", id, revision)
        .stream()
        .findFirst()
        .orElse(Map.of());
  }

  record Action(String title, String... fields) {}

  Map<String, Action> actions(long id, Map<String, Object> t) {
    var a = new LinkedHashMap<String, Action>();
    a.put("delete", new Action("Delete task"));
    if (!"open".equals(t.get("state"))) return a;
    research.commands(a, id, t, "openai".equals(chatProvider));
    a.put("goal", new Action("Edit goal", "text"));
    a.put("decision", new Action("Record decision", "text", "private"));
    a.put("action", new Action("Add an action", "text", "day"));
    a.put("handoff", new Action("Record a handoff", "text", "owner", "day"));
    a.put("deadline", new Action("Set or clear external deadline", "day"));
    a.put("note", new Action("Add a note", "text", "private"));
    for (var item : items(id))
      if (((Number) item.get("done")).intValue() == 0) {
        if ("".equals(item.get("owner"))
            && (item.get("text").toString().stripTrailing().endsWith("?")
                || !"".equals(item.get("answers"))))
          a.put("answer-" + item.get("id"), new Action("Answer question", "text", "private"));
        a.put("finish-" + item.get("id"), new Action("Complete · " + item.get("text")));
      }
    var p = proposal(id, revision(t));
    if ("ready".equals(p.get("status"))) {
      a.put("accept", new Action("Accept suggestion", "feedback"));
      a.put("edit", new Action("Edit suggestion", "text", "feedback"));
      a.put("dismiss", new Action("Dismiss suggestion", "feedback"));
    }
    if ("failed".equals(p.get("status"))) a.put("retry", new Action("Retry suggestion"));
    a.put("achieved", new Action("Mark goal achieved"));
    a.put("dropped", new Action("Drop goal"));
    return a;
  }

  Long replay(String key, String fingerprint) {
    try {
      UUID.fromString(key);
    } catch (Exception e) {
      throw bad("Supply a UUID command key");
    }
    var hits = db.queryForList("select * from receipt where key=?", key);
    if (hits.isEmpty()) return null;
    if (!hits.get(0).get("fingerprint").equals(fingerprint)) throw conflict();
    return ((Number) hits.get(0).get("task")).longValue();
  }

  void record(long id, String event) {
    db.update(
        "insert into history(task,at,event) values(?,?,?)", id, clock.instant().toString(), event);
  }

  void queue(long id, int rev) {
    db.update("insert into proposal(task,revision,status) values(?,?,'queued')", id, rev);
  }

  @Transactional
  public long create(String key, String text) {
    text = required(Map.of("text", text), "text");
    String hash = Api.digest("create", text);
    Long prior = replay(key, hash);
    if (prior != null) return prior;
    db.update("insert into task(original,goal) values(?,?)", text, text);
    long id = db.queryForObject("select last_insert_rowid()", Long.class);
    record(id, "Captured · " + text);
    queue(id, 1);
    db.update("insert into receipt values(?,?,?)", key, hash, id);
    return id;
  }

  @Transactional
  public void change(
      long id, int rev, String cmd, Map<String, String> input, String key, String fingerprint) {
    if (replay(key, fingerprint) != null) return;
    var t = task(id);
    if (revision(t) != rev) throw conflict();
    if (!actions(id, t).containsKey(cmd)) throw conflict();
    if (cmd.equals("delete")) {
      // Keep the ID and command receipts so delayed retries cannot recreate or target another task.
      int updated =
          db.update(
              "update task set state='deleted',original='',goal='',deadline=null,next_item=null,"
                  + "revision=revision+1 where id=? and revision=?",
              id,
              rev);
      if (updated != 1) throw conflict();
      research.cancel(id);
      db.update(
          "delete from research_result where search in (select id from step_search where task=?)",
          id);
      db.update("update step_search set query='' where task=?", id);
      db.update("delete from evidence where task=?", id);
      db.update("delete from item where task=?", id);
      db.update("delete from history where task=?", id);
      db.update("delete from proposal where task=?", id);
      db.update("insert into receipt values(?,?,?)", key, fingerprint, id);
      return;
    }
    String event;
    if (cmd.startsWith("research-")
        || cmd.equals("cancel-research")
        || cmd.startsWith("pick-result-")) {
      event = research.change(this, id, cmd, input);
      advance(id, rev, event, key, fingerprint, cmd.startsWith("pick-result-"));
      return;
    }
    if (cmd.startsWith("answer-")) {
      long item = Long.parseLong(cmd.substring(7));
      String question =
          db.queryForObject("select text from item where task=? and id=?", String.class, id, item);
      String answer = required(input, "text");
      String decision = question + " — " + answer;
      boolean priv = Boolean.parseBoolean(value(input, "private"));
      db.update(
          "insert into evidence(task,text,private) values(?,?,?)", id, decision, priv ? 1 : 0);
      db.update(
          "update item set done=1, answer_evidence=last_insert_rowid() where task=? and id=?",
          id,
          item);
      event = "Decision · " + decision;
    } else if (cmd.startsWith("finish-")) {
      long item = Long.parseLong(cmd.substring(7));
      event =
          "Completed · "
              + db.queryForObject("select text from item where id=?", String.class, item);
      db.update("update item set done=1 where id=? and task=?", item, id);
    } else
      event =
          switch (cmd) {
            case "goal" -> {
              var text = required(input, "text");
              db.update("update task set goal=? where id=?", text, id);
              yield "Goal updated · " + text;
            }
            case "deadline" -> {
              String day = date(input, "day");
              db.update("update task set deadline=? where id=?", day, id);
              yield day == null ? "Cleared deadline" : "External deadline · " + day;
            }
            case "decision", "note" -> {
              var text = required(input, "text");
              boolean priv = Boolean.parseBoolean(value(input, "private"));
              db.update(
                  "insert into evidence(task,text,private) values(?,?,?)", id, text, priv ? 1 : 0);
              yield (cmd.equals("decision") ? "Decision · " : "Note · ") + text;
            }
            case "action", "handoff" -> {
              String text = required(input, "text");
              String owner = cmd.equals("handoff") ? required(input, "owner") : "";
              addItem(id, text, owner, date(input, "day"));
              yield owner.isEmpty()
                  ? "Added action · " + text
                  : "Waiting on " + owner + " · " + text;
            }
            case "accept", "edit", "dismiss" -> {
              var p = proposal(id, rev);
              String text = cmd.equals("edit") ? required(input, "text") : (String) p.get("action");
              db.update(
                  "update proposal set status=?,correction=?,feedback=? where task=? and"
                      + " revision=?",
                  cmd,
                  text,
                  value(input, "feedback"),
                  id,
                  rev);
              if (!cmd.equals("dismiss")) {
                useProposal(id, p, text);
              }
              yield "Suggestion " + cmd + " · " + text;
            }
            case "retry" -> "Requested another suggestion";
            case "achieved", "dropped" -> {
              research.cancel(id);
              db.update("update task set state=? where id=?", cmd, id);
              yield "Goal " + cmd;
            }
            default -> throw bad("Unknown command");
          };
    advance(
        id,
        rev,
        event,
        key,
        fingerprint,
        !Set.of("accept", "edit", "dismiss", "achieved", "dropped").contains(cmd));
  }

  long useProposal(long id, Map<String, Object> p, String text) {
    var same =
        db.queryForList(
            "select id from item where task=? and text=? and owner='' and done=0 order"
                + " by id limit 1",
            Long.class,
            id,
            text);
    long next;
    if (same.isEmpty()) {
      addItem(id, text, "", null);
      next = db.queryForObject("select last_insert_rowid()", Long.class);
    } else next = same.get(0);
    db.update(
        "update item set answers=?,research_query=? where id=?",
        text.equals(p.get("action")) ? p.get("answers") : "",
        text.equals(p.get("action")) ? p.get("research_query") : "",
        next);
    db.update("update task set next_item=? where id=?", next, id);
    return next;
  }

  void addItem(long id, String text, String owner, String day) {
    db.update("insert into item(task,text,owner,day) values(?,?,?,?)", id, text, owner, day);
  }

  void advance(long id, int rev, String event, String key, String hash, boolean suggest) {
    if (db.update("update task set revision=revision+1 where id=? and revision=?", id, rev) != 1)
      throw conflict();
    research.cancelObsolete(id);
    record(id, event);
    if (suggest) queue(id, rev + 1);
    db.update("insert into receipt values(?,?,?)", key, hash, id);
  }
}
