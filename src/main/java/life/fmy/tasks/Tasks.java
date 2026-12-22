package life.fmy.tasks;

import static life.fmy.shared.ApplicationError.*;
import static life.fmy.shared.Input.*;

import java.time.*;
import java.util.*;
import life.fmy.shared.CommandFingerprint;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Tasks {
  final TaskStore store;
  final Clock clock;
  final ResearchJobs research;

  @org.springframework.beans.factory.annotation.Value("${spring.ai.model.chat:none}")
  String chatProvider;

  Tasks(TaskStore store, Clock clock, ResearchStore researchStore) {
    this.store = store;
    this.research = new ResearchJobs(researchStore);
    this.clock = clock;
  }

  TaskStore store() {
    return store;
  }

  ResearchJobs research() {
    return research;
  }

  Map<String, Object> task(long id) {
    var rows = store.loadTask(id);
    if (rows.isEmpty()) throw missing();
    return rows.get(0);
  }

  int revision(Map<String, Object> task) {
    return ((Number) task.get("revision")).intValue();
  }

  List<Map<String, Object>> items(long id) {
    return store.loadItems(id);
  }

  Map<String, Object> proposal(long id, int revision) {
    return store.loadProposal(id, revision).stream().findFirst().orElse(Map.of());
  }

  boolean aiEnabled() {
    return "openai".equals(chatProvider);
  }

  record Action(String title, String... fields) {}

  Map<String, Action> actions(long id, Map<String, Object> t) {
    var a = new LinkedHashMap<String, Action>();
    a.put("delete", new Action("Delete task"));
    if (!"open".equals(t.get("state"))) return a;
    research.commands(a, id, t, aiEnabled());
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
    var hits = store.receipt(key);
    if (hits.isEmpty()) return null;
    if (!hits.get(0).get("fingerprint").equals(fingerprint)) throw conflict();
    return ((Number) hits.get(0).get("task")).longValue();
  }

  void record(long id, String event) {
    store.recordHistory(id, clock.instant().toString(), event);
  }

  void queue(long id, int rev) {
    store.queueProposal(id, rev);
  }

  @Transactional
  public long create(String key, String text) {
    text = required(Map.of("text", text), "text");
    String hash = CommandFingerprint.digest("create", text);
    Long prior = replay(key, hash);
    if (prior != null) return prior;
    store.capture(text, text);
    long id = store.lastId();
    record(id, "Captured · " + text);
    queue(id, 1);
    store.remember(key, hash, id);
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
      int updated = store.deleteTask(id, rev);
      if (updated != 1) throw conflict();
      research.cancel(id);
      store.deleteResearchResults(id);
      store.clearResearchQuery(id);
      store.deleteEvidence(id);
      store.deleteItems(id);
      store.deleteHistory(id);
      store.deleteProposals(id);
      store.remember(key, fingerprint, id);
      return;
    }
    String event;
    if (cmd.startsWith("research-")
        || cmd.equals("cancel-research")
        || cmd.startsWith("pick-result-")) {
      event = researchChange(id, cmd, input);
      advance(id, rev, event, key, fingerprint, cmd.startsWith("pick-result-"));
      return;
    }
    if (cmd.startsWith("answer-")) {
      long item = Long.parseLong(cmd.substring(7));
      String question = store.question(id, item);
      String answer = required(input, "text");
      String decision = question + " — " + answer;
      boolean priv = Boolean.parseBoolean(value(input, "private"));
      store.recordEvidence(id, decision, priv ? 1 : 0);
      store.answerItem(id, item);
      event = "Decision · " + decision;
    } else if (cmd.startsWith("finish-")) {
      long item = Long.parseLong(cmd.substring(7));
      event = "Completed · " + store.itemText(item);
      store.finishItem(item, id);
    } else
      event =
          switch (cmd) {
            case "goal" -> {
              var text = required(input, "text");
              store.updateGoal(text, id);
              yield "Goal updated · " + text;
            }
            case "deadline" -> {
              String day = date(input, "day");
              store.updateDeadline(day, id);
              yield day == null ? "Cleared deadline" : "External deadline · " + day;
            }
            case "decision", "note" -> {
              var text = required(input, "text");
              boolean priv = Boolean.parseBoolean(value(input, "private"));
              store.recordEvidence(id, text, priv ? 1 : 0);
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
              store.reviewProposal(cmd, text, value(input, "feedback"), id, rev);
              if (!cmd.equals("dismiss")) {
                useProposal(id, p, text);
              }
              yield "Suggestion " + cmd + " · " + text;
            }
            case "retry" -> "Requested another suggestion";
            case "achieved", "dropped" -> {
              research.cancel(id);
              store.closeTask(cmd, id);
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

  private String researchChange(long id, String cmd, Map<String, String> input) {
    if (cmd.startsWith("research-")) {
      String query = required(input, "query");
      if (query.length() > 500) throw bad("Use up to 500 characters for the search");
      var t = task(id);
      int rev = revision(t);
      var p = proposal(id, rev);
      long item;
      if ("ready".equals(p.get("status"))) {
        item = useProposal(id, p, (String) p.get("action"));
        store.reviewProposal("accept", (String) p.get("action"), null, id, rev);
      } else item = research.currentItem(id);
      return research.start(id, item, query);
    }
    if (cmd.equals("cancel-research")) {
      research.cancel(id);
      return "Ended research for this step";
    }
    var selected = research.choose(id, Integer.parseInt(cmd.substring("pick-result-".length())));
    String decision =
        store.question(id, selected.item())
            + " — "
            + selected.name()
            + " · "
            + selected.summary()
            + " · "
            + selected.source();
    store.recordEvidence(id, decision, 0);
    store.answerItem(id, selected.item());
    return "Selected research result · " + decision;
  }

  long useProposal(long id, Map<String, Object> p, String text) {
    var same = store.matchingItem(id, text);
    long next;
    if (same.isEmpty()) {
      addItem(id, text, "", null);
      next = store.lastId();
    } else next = same.get(0);
    store.copyProposalDetails(
        text.equals(p.get("action")) ? (String) p.get("answers") : "",
        text.equals(p.get("action")) ? (String) p.get("research_query") : "",
        next);
    store.designateItem(next, id);
    return next;
  }

  void addItem(long id, String text, String owner, String day) {
    store.addItem(id, text, owner, day);
  }

  void advance(long id, int rev, String event, String key, String hash, boolean suggest) {
    if (store.advanceRevision(id, rev) != 1) throw conflict();
    research.cancelObsolete(id);
    record(id, event);
    if (suggest) queue(id, rev + 1);
    store.remember(key, hash, id);
  }
}
