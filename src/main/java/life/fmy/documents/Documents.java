package life.fmy.documents;

import java.security.*;
import java.util.*;
import life.fmy.shared.*;
import life.fmy.tasks.*;
import org.springframework.stereotype.Service;

@Service
class Documents {
  private final TaskQueries tasks;
  private final TaskEdits edits;
  private final DocumentStore store;
  private final PdfTextExtractor extractor;

  Documents(TaskQueries tasks, TaskEdits edits, DocumentStore store, PdfTextExtractor extractor) {
    this.tasks = tasks;
    this.edits = edits;
    this.store = store;
    this.extractor = extractor;
  }

  TaskQueries.Header header(long id) {
    return tasks.header(id);
  }

  List<DocumentStore.Document> list(long id) {
    return store.list(id);
  }

  void upload(long id, int rev, String key, String name, byte[] bytes)
      throws NoSuchAlgorithmException {
    String hash =
        CommandFingerprint.digest(
            "upload",
            Long.toString(id),
            Integer.toString(rev),
            name,
            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
    edits.changeEvidence(
        id,
        rev,
        key,
        hash,
        "Attached private PDF · " + name,
        () -> store.attach(id, extractor.text(bytes), bytes, name));
  }

  void excerpt(long id, long doc, int rev, String key, String text, boolean priv) {
    String selected = Input.required(Map.of("text", text), "text");
    String hash =
        CommandFingerprint.digest("excerpt", "" + id, "" + rev, "" + doc, selected, "" + priv);
    edits.changeEvidence(
        id,
        rev,
        key,
        hash,
        "Saved document excerpt",
        () -> {
          if (store.excerpt(id, doc, selected, priv) != 1)
            throw ApplicationError.bad("Unknown document");
        });
  }

  Optional<byte[]> file(long id, long doc) {
    return store.file(id, doc);
  }
}
