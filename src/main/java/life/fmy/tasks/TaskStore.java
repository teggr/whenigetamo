package life.fmy.tasks;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** SQLite persistence for task lifecycle, steps, decisions and receipts. Not a feature API. */
@org.springframework.stereotype.Repository
class TaskStore {
  private final JdbcTemplate db;

  TaskStore(JdbcTemplate db) {
    this.db = db;
  }

  List<Map<String, Object>> loadTask(long id) {
    return db.queryForList("select * from task where id=? and state<>'deleted'", id);
  }

  List<Map<String, Object>> loadItems(long id) {
    return db.queryForList(
        "select i.*, substr(e.text, length(i.text)+4) as recorded_answer from item i"
            + " left join evidence e on e.id=i.answer_evidence where i.task=? order by i.done,i.id",
        id);
  }

  List<Map<String, Object>> loadProposal(long id, int revision) {
    return db.queryForList("select * from proposal where task=? and revision=?", id, revision);
  }

  List<Map<String, Object>> receipt(String key) {
    return db.queryForList("select * from receipt where key=?", key);
  }

  int recordHistory(long id, String at, String event) {
    return db.update("insert into history(task,at,event) values(?,?,?)", id, at, event);
  }

  int queueProposal(long id, int rev) {
    return db.update("insert into proposal(task,revision,status) values(?,?,'queued')", id, rev);
  }

  int capture(String text, String goal) {
    return db.update("insert into task(original,goal) values(?,?)", text, goal);
  }

  Long lastId() {
    return db.queryForObject("select last_insert_rowid()", Long.class);
  }

  int remember(String key, String hash, long id) {
    return db.update("insert into receipt values(?,?,?)", key, hash, id);
  }

  int deleteTask(long id, int rev) {
    return db.update(
        "update task set state='deleted',original='',goal='',deadline=null,next_item=null,"
            + "revision=revision+1 where id=? and revision=?",
        id,
        rev);
  }

  int deleteResearchResults(long id) {
    return db.update(
        "delete from research_result where search in (select id from step_search where task=?)",
        id);
  }

  int clearResearchQuery(long id) {
    return db.update("update step_search set query='' where task=?", id);
  }

  int deleteEvidence(long id) {
    return db.update("delete from evidence where task=?", id);
  }

  int deleteItems(long id) {
    return db.update("delete from item where task=?", id);
  }

  int deleteHistory(long id) {
    return db.update("delete from history where task=?", id);
  }

  int deleteProposals(long id) {
    return db.update("delete from proposal where task=?", id);
  }

  String question(long id, long item) {
    return db.queryForObject("select text from item where task=? and id=?", String.class, id, item);
  }

  int answerItem(long id, long item) {
    return db.update(
        "update item set done=1, answer_evidence=last_insert_rowid() where task=? and id=?",
        id,
        item);
  }

  String itemText(long item) {
    return db.queryForObject("select text from item where id=?", String.class, item);
  }

  int finishItem(long item, long id) {
    return db.update("update item set done=1 where id=? and task=?", item, id);
  }

  int updateGoal(String text, long id) {
    return db.update("update task set goal=? where id=?", text, id);
  }

  int updateDeadline(String day, long id) {
    return db.update("update task set deadline=? where id=?", day, id);
  }

  int recordEvidence(long id, String text, int priv) {
    return db.update("insert into evidence(task,text,private) values(?,?,?)", id, text, priv);
  }

  int reviewProposal(String cmd, String text, String feedback, long id, int rev) {
    return db.update(
        "update proposal set status=?,correction=?,feedback=? where task=? and" + " revision=?",
        cmd,
        text,
        feedback,
        id,
        rev);
  }

  int closeTask(String cmd, long id) {
    return db.update("update task set state=? where id=?", cmd, id);
  }

  List<Long> matchingItem(long id, String text) {
    return db.queryForList(
        "select id from item where task=? and text=? and owner='' and done=0 order"
            + " by id limit 1",
        Long.class,
        id,
        text);
  }

  int copyProposalDetails(String answers, String query, long next) {
    return db.update("update item set answers=?,research_query=? where id=?", answers, query, next);
  }

  int designateItem(long next, long id) {
    return db.update("update task set next_item=? where id=?", next, id);
  }

  int addItem(long id, String text, String owner, String day) {
    return db.update("insert into item(task,text,owner,day) values(?,?,?,?)", id, text, owner, day);
  }

  int advanceRevision(long id, int rev) {
    return db.update("update task set revision=revision+1 where id=? and revision=?", id, rev);
  }

  List<Map<String, Object>> all() {
    return db.queryForList("select * from task where state<>'deleted' order by id");
  }

  List<Map<String, Object>> history(long id) {
    return db.queryForList("select at,event from history where task=? order by id desc", id);
  }

  List<Map<String, Object>> evidence(long id) {
    return db.queryForList(
        "select id,case when file is null then text else filename end as label,private from"
            + " evidence where task=? order by id",
        id);
  }

  List<Map<String, Object>> reviews(long id) {
    return db.queryForList(
        "select revision,action,reason,correction,feedback,status from proposal where task=? and"
            + " status in ('accept','edit','dismiss') order by revision desc",
        id);
  }

  List<Map<String, Object>> nextSuggestion() {
    return db.queryForList(
        "select t.* from task t join proposal p on p.task=t.id and p.revision=t.revision where"
            + " t.state='open' and p.status='queued' order by t.id limit 1");
  }

  List<Map<String, Object>> publicEvidence(long id) {
    return db.queryForList(
        "select id,text from evidence where task=? and private=0 and file is null order by id", id);
  }

  void failSuggestion(long id, int rev) {
    db.update(
        "update proposal set status='failed' where task=? and revision=? and status='queued'",
        id,
        rev);
  }

  int publishSuggestion(
      long id, int rev, String action, String reason, String refs, String answers, String query) {
    return db.update(
        "update proposal set status='ready',action=?,reason=?,refs=?,answers=?,research_query=?"
            + " where task=? and revision=? and status='queued' and revision=(select revision from"
            + " task where id=?)",
        action,
        reason,
        refs,
        answers,
        query,
        id,
        rev,
        id);
  }

  List<Map<String, Object>> allReviews() {
    return db.queryForList(
        "select t.goal,p.* from proposal p join task t on t.id=p.task where p.status in"
            + " ('accept','edit','dismiss') order by t.id,p.revision desc");
  }
}
