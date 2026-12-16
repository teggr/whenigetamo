package life.fmy.documents;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class DocumentStore {
  private final JdbcTemplate db;

  DocumentStore(JdbcTemplate db) {
    this.db = db;
  }

  record Document(long id, String filename, String text) {}

  List<Document> list(long id) {
    return db.query(
        "select id,filename,text from evidence where task=? and file is not null order by id",
        (rs, n) -> new Document(rs.getLong("id"), rs.getString("filename"), rs.getString("text")),
        id);
  }

  void attach(long id, String text, byte[] bytes, String name) {
    db.update(
        "insert into evidence(task,text,private,file,filename) values(?,?,1,?,?)",
        id,
        text,
        bytes,
        name);
  }

  int excerpt(long id, long doc, String text, boolean priv) {
    return db.update(
        "insert into evidence(task,text,private,parent) select task,?,?,id from evidence where"
            + " task=? and id=? and file is not null",
        text,
        priv ? 1 : 0,
        id,
        doc);
  }

  Optional<byte[]> file(long id, long doc) {
    return db
        .query(
            "select file from evidence where task=? and id=? and file is not null",
            (rs, n) -> rs.getBytes(1),
            id,
            doc)
        .stream()
        .findFirst();
  }
}
