package life.fmy;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

final class ResearchJobs {
  private final JdbcTemplate db;

  ResearchJobs(JdbcTemplate db) {
    this.db = db;
  }

  // The Overview shows a ready suggestion first, otherwise the designated open owner step.
  private static final String CURRENT_ITEM =
      """
      select i.id from item i join task t on t.id=i.task
      where t.id=? and t.state='open' and i.done=0 and i.owner=''
      and not exists (select 1 from proposal p where p.task=t.id and p.revision=t.revision and p.status='ready')
      order by (i.id=t.next_item) desc,i.id limit 1
      """;

  Map<String, Object> latest(long task) {
    return db
        .queryForList(
            "select id,item_id,query,status from step_search where item_id=("
                + CURRENT_ITEM
                + ") order by rowid desc limit 1",
            task)
        .stream()
        .findFirst()
        .orElse(Map.of());
  }

  List<Map<String, Object>> options(Object id) {
    return db.queryForList(
        "select slot,name,summary,source from research_result where search=? order by slot", id);
  }

  void commands(
      Map<String, Tasks.Action> actions, long id, Map<String, Object> task, boolean enabled) {
    var job = latest(id);
    String state = Objects.toString(job.get("status"), "");
    if (state.equals("waiting") || state.equals("review")) {
      actions.put(
          "cancel-research",
          new Tasks.Action(state.equals("waiting") ? "Cancel search" : "Discard results"));
      if (state.equals("review"))
        for (var option : options(job.get("id")))
          actions.put(
              "pick-result-" + option.get("slot"),
              new Tasks.Action("Choose " + option.get("name")));
    } else if (enabled) {
      var targets =
          db.queryForList(
              "select 'research-proposal-' || revision from proposal where task=? and revision=?"
                  + " and status='ready' and research_query<>'' union all select 'research-item-'"
                  + " || id from item where id=("
                  + CURRENT_ITEM
                  + ") and research_query<>''",
              String.class,
              id,
              task.get("revision"),
              id);
      for (String target : targets)
        actions.put(target, new Tasks.Action("Research this step", "query"));
    }
  }

  void cancel(long id) {
    db.update(
        "update step_search set status='cancelled',checked=0 where task=? and status in"
            + " ('waiting','review')",
        id);
  }

  void cancelObsolete(long id) {
    db.update(
        "update step_search set status='cancelled',checked=0 where task=? and status in"
            + " ('waiting','review') and item_id is not ("
            + CURRENT_ITEM
            + ")",
        id,
        id);
  }

  String change(Tasks tasks, long id, String cmd, Map<String, String> input) {
    if (cmd.startsWith("research-")) {
      String query = Tasks.required(input, "query");
      if (query.length() > 500) throw Tasks.bad("Use up to 500 characters for the search");
      var task = tasks.task(id);
      int rev = tasks.revision(task);
      var p = tasks.proposal(id, rev);
      long item;
      if ("ready".equals(p.get("status"))) {
        item = tasks.useProposal(id, p, (String) p.get("action"));
        db.update(
            "update proposal set status='accept',correction=action where task=? and revision=?",
            id,
            rev);
      } else item = db.queryForObject(CURRENT_ITEM, Long.class, id);
      db.update(
          "insert into step_search(id,task,item_id,query,status) values(?,?,?,?,'waiting')",
          UUID.randomUUID().toString(),
          id,
          item,
          query);
      return "Asked the assistant to research · " + query;
    }
    if (cmd.equals("cancel-research")) {
      cancel(id);
      return "Ended research for this step";
    }
    var job = latest(id);
    int slot = Integer.parseInt(cmd.substring("pick-result-".length()));
    var option =
        db.queryForMap(
            "select * from research_result where search=? and slot=?", job.get("id"), slot);
    db.update("update step_search set chosen=?,status='chosen' where id=?", slot, job.get("id"));
    Object item = job.get("item_id");
    String question = db.queryForObject("select text from item where id=?", String.class, item);
    String decision =
        question
            + " — "
            + option.get("name")
            + " · "
            + option.get("summary")
            + " · "
            + option.get("source");
    db.update("insert into evidence(task,text,private) values(?,?,0)", id, decision);
    db.update("update item set done=1,answer_evidence=last_insert_rowid() where id=?", item);
    return "Selected research result · " + decision;
  }
}
