package life.fmy.tasks;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class ResearchStore {
  private final JdbcTemplate db;

  ResearchStore(JdbcTemplate db) {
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

  List<String> targets(long id, int revision) {
    return db.queryForList(
        "select 'research-proposal-' || revision from proposal where task=? and revision=?"
            + " and status='ready' and research_query<>'' union all select 'research-item-'"
            + " || id from item where id=("
            + CURRENT_ITEM
            + ") and research_query<>''",
        String.class,
        id,
        revision,
        id);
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

  long currentItem(long id) {
    return db.queryForObject(CURRENT_ITEM, Long.class, id);
  }

  void start(long id, long item, String query) {
    db.update(
        "insert into step_search(id,task,item_id,query,status) values(?,?,?,?,'waiting')",
        UUID.randomUUID().toString(),
        id,
        item,
        query);
  }

  ResearchJobs.Selection choose(long id, int slot) {
    var job = latest(id);
    var option =
        db.queryForMap(
            "select * from research_result where search=? and slot=?", job.get("id"), slot);
    db.update("update step_search set chosen=?,status='chosen' where id=?", slot, job.get("id"));
    return new ResearchJobs.Selection(
        ((Number) job.get("item_id")).longValue(),
        (String) option.get("name"),
        (String) option.get("summary"),
        (String) option.get("source"));
  }

  record Job(String id, String remote, String query, boolean waiting, long age) {}

  Job next() {
    var jobs =
        db.query(
            "select *,unixepoch()-started as age from step_search where checked<=unixepoch() and"
                + " (status='waiting' or (status in ('cancelled','failed') and remote_id is not"
                + " null)) order by checked,rowid limit 1",
            (rs, n) ->
                new Job(
                    rs.getString("id"),
                    rs.getString("remote_id"),
                    rs.getString("query"),
                    rs.getString("status").equals("waiting"),
                    rs.getLong("age")));
    return jobs.isEmpty() ? null : jobs.get(0);
  }

  void checkLater(String id, int seconds) {
    db.update("update step_search set checked=unixepoch()+? where id=?", seconds, id);
  }

  void forgetRemote(String id) {
    db.update("update step_search set remote_id=null where id=?", id);
  }

  void remote(String id, String remote) {
    db.update("update step_search set remote_id=? where id=?", remote, id);
  }

  void fail(String id) {
    db.update("update step_search set status='failed' where id=? and status='waiting'", id);
  }

  void publish(String id, List<ResearchProvider.Finding> options) {
    int changed =
        db.update(
            "update step_search set status=?,remote_id=null where id=? and status='waiting'",
            options.isEmpty() ? "empty" : "review",
            id);
    if (changed == 0) return;
    for (int n = 0; n < options.size(); n++) {
      var o = options.get(n);
      db.update(
          "insert into research_result values(?,?,?,?,?)",
          id,
          n,
          o.name(),
          o.summary(),
          o.source());
    }
  }
}
