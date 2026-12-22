package life.fmy.feedback;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

@org.springframework.stereotype.Repository
class FeedbackStore {
  private final JdbcTemplate db;

  FeedbackStore(JdbcTemplate db) {
    this.db = db;
  }

  List<Map<String, Object>> observations() {
    return db.queryForList("select * from observation order by at desc");
  }

  void record(String key, String at, String kind, String text) {
    db.update(
        "insert into observation values(?,?,?,?) on conflict(key) do nothing", key, at, kind, text);
  }
}
