package life.fmy.suggestions;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.regex.Pattern;
import life.fmy.tasks.SuggestionQueue;
import org.springframework.stereotype.Component;

@Component
public class Suggestions {
  public record Proposed(
      String type,
      String action,
      String reason,
      List<Integer> evidenceIds,
      List<String> answers,
      String researchQuery) {}

  public record Work(long id, int revision, String payload, Set<Integer> allowed) {}

  private static final Pattern SECRET =
      Pattern.compile(
          "(?is)-----BEGIN [^-]*PRIVATE KEY-----.*?(?:-----END [^-]*PRIVATE"
              + " KEY-----|$)|(?i:(?:password|passwd|api[ _-]?key|secret|access["
              + " _-]?token)\\s*[:=]\\s*[^\\s,;]+|Bearer\\s+[\\w.=-]+|(?:sk-|ghp_|github_pat_|AKIA|xox[baprs]-)[A-Za-z0-9_-]{8,})");
  final SuggestionQueue queue;
  final ObjectMapper json;
  final SuggestionGenerator generator;

  public Suggestions(SuggestionQueue queue, ObjectMapper json, SuggestionGenerator generator) {
    this.queue = queue;
    this.json = json;
    this.generator = generator;
  }

  // Withhold the whole field when it appears to carry a credential. This also
  // avoids leaking the rest of a quoted password containing whitespace.
  private static final Pattern NAMED_SECRET =
      Pattern.compile("(?i)(password|passwd|api[ _-]?key|secret|access[ _-]?token)[\"']?\\s*[:=]");

  String safe(String value) {
    if (NAMED_SECRET.matcher(value).find()) return "[redacted]";
    return SECRET.matcher(value).replaceAll("[redacted]");
  }

  public Work next() {
    var pending = queue.next();
    if (pending == null) return null;
    var context = new LinkedHashMap<String, Object>();
    context.put("goal", safe(pending.goal()));
    context.put("deadline", pending.deadline());
    context.put(
        "items",
        pending.items().stream()
            .map(
                i ->
                    Map.of(
                        "text",
                        safe(i.text()),
                        "owner",
                        safe(i.owner()),
                        "day",
                        Objects.toString(i.day(), ""),
                        "status",
                        i.answered() ? "question answered" : i.done() ? "completed" : "open"))
            .toList());
    var ids = new HashSet<Integer>();
    var evidence = new ArrayList<Object>();
    for (var item : pending.evidence()) {
      ids.add(item.id());
      evidence.add(Map.of("id", item.id(), "text", safe(item.text())));
    }
    context.put("evidence", evidence);
    try {
      return new Work(pending.id(), pending.revision(), json.writeValueAsString(context), ids);
    } catch (Exception e) {
      throw new IllegalStateException("Invalid task context");
    }
  }

  public void poll() {
    if (!generator.available()) return;
    Work work = next();
    if (work == null) return;
    try {
      save(work, generator.generate(work.payload()));
    } catch (RuntimeException e) {
      queue.fail(work.id(), work.revision());
    }
  }

  public void save(Work w, Proposed p) {
    if (p == null
        || !"add-action".equals(p.type())
        || p.action() == null
        || p.action().isBlank()
        || p.action().length() > 500
        || p.reason() == null
        || p.reason().isBlank()
        || p.reason().length() > 1500
        || p.evidenceIds() == null
        || !w.allowed().containsAll(p.evidenceIds()))
      throw new IllegalArgumentException("Invalid proposal");
    var answers = new LinkedHashSet<String>();
    if (p.answers() != null) {
      for (String answer : p.answers()) {
        if (answer == null) continue;
        String label = answer.strip();
        if (!label.isEmpty()
            && label.length() <= 32
            && label.lines().count() == 1
            && !label.matches("(?i)other[.….]*")) answers.add(label);
        if (answers.size() == 3) break;
      }
    }
    queue.publish(
        w.id(),
        w.revision(),
        p.action(),
        p.reason(),
        p.evidenceIds().toString(),
        String.join("\n", answers),
        p.researchQuery() != null
                && p.researchQuery().length() <= 500
                && !SECRET.matcher(p.researchQuery()).find()
            ? p.researchQuery().strip()
            : "");
  }
}
