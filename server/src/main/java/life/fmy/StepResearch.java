package life.fmy;

import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
    name = "spring.ai.model.chat",
    havingValue = "openai")
final class StepResearch {
  private static final Logger log = LoggerFactory.getLogger(StepResearch.class);
  private final JdbcTemplate db;
  private final TransactionTemplate tx;
  private final ObjectMapper json;
  private final String key, model, endpoint;
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

  StepResearch(
      JdbcTemplate db,
      TransactionTemplate tx,
      ObjectMapper json,
      @Value("${spring.ai.openai.api-key:}") String key,
      @Value("${spring.ai.openai.chat.options.model}") String model,
      @Value("${spring.ai.openai.base-url:https://api.openai.com}") String base) {
    this.db = db;
    this.tx = tx;
    this.json = json;
    this.key = key;
    this.model = model;
    this.endpoint = base.replaceAll("/+$", "") + "/v1/responses";
  }

  @Scheduled(fixedDelayString = "${fmy.research-poll-ms:1500}")
  void tick() {
    var jobs =
        db.queryForList(
            """
            select *, unixepoch()-started as age from step_search
            where checked <= unixepoch() and (status='waiting' or (status in ('cancelled','failed') and remote_id is not null))
            order by checked,rowid limit 1
            """);
    if (jobs.isEmpty()) return;
    var job = jobs.get(0);
    String id = (String) job.get("id"), remote = (String) job.get("remote_id");
    db.update("update step_search set checked=unixepoch()+2 where id=?", id);
    boolean waiting = "waiting".equals(job.get("status"));
    try {
      if (!waiting) {
        var r = request("/" + remote + "/cancel", Map.of(), id + "-cancel");
        if (r.statusCode() / 100 == 2 || Set.of(400, 404, 409).contains(r.statusCode()))
          db.update("update step_search set remote_id=null where id=?", id);
        return;
      }
      if (((Number) job.get("age")).longValue() > 600 || key.isBlank()) {
        fail(id);
        return;
      }
      if (remote == null) {
        var body = new LinkedHashMap<String, Object>();
        body.put("model", model);
        body.put("background", true);
        body.put("tools", List.of(Map.of("type", "web_search")));
        body.put("tool_choice", "required");
        body.put(
            "instructions",
            "Use public web search to answer the supplied research question. Return up to three"
                + " distinct, relevant findings or options that the user can choose between. Prefer"
                + " primary sources. Return only JSON with a results array. Each result must have"
                + " name (short descriptive title), summary (concise sourced finding), and source"
                + " (exact consulted URL). Return an empty array if nothing can be verified. Do not"
                + " contact anyone or take external actions.");
        body.put("input", json.writeValueAsString(Map.of("question", job.get("query"))));
        var response = request("", body, id);
        if (!ok(response, id)) return;
        String handle = json.readTree(response.body()).path("id").asText();
        if (!handle.matches("resp_[A-Za-z0-9_-]+")) {
          fail(id);
          return;
        }
        // A cancellation may arrive while the provider is accepting the request.
        db.update("update step_search set remote_id=? where id=?", handle, id);
        return;
      }
      var response =
          request("/" + remote + "?include%5B%5D=web_search_call.action.sources", null, id);
      if (!ok(response, id)) return;
      var result = json.readTree(response.body());
      switch (result.path("status").asText()) {
        case "queued", "in_progress" -> {}
        case "completed" -> publish(id, result);
        default -> fail(id);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      fail(id);
    } catch (IOException e) {
      log.warn("Step research connection interrupted; retrying job {}", id);
    }
  }

  private HttpResponse<String> request(String path, Map<String, ?> body, String requestId)
      throws IOException, InterruptedException {
    var req =
        HttpRequest.newBuilder(URI.create(endpoint + path))
            .timeout(Duration.ofSeconds(20))
            .header("Authorization", "Bearer " + key);
    if (body != null)
      req.header("Content-Type", "application/json")
          .header("Idempotency-Key", requestId)
          .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
    return client.send(req.build(), HttpResponse.BodyHandlers.ofString());
  }

  private boolean ok(HttpResponse<String> response, String id) {
    int status = response.statusCode();
    if (status / 100 == 2) return true;
    if (status != 429 && status / 100 != 5) fail(id);
    else db.update("update step_search set checked=unixepoch()+15 where id=?", id);
    log.warn("Step research provider returned HTTP {} for {}", status, id);
    return false;
  }

  private void fail(String id) {
    db.update("update step_search set status='failed' where id=? and status='waiting'", id);
  }

  void publish(String id, JsonNode result) throws IOException {
    var sources = new HashSet<String>();
    String text = "";
    for (var output : result.path("output")) {
      if ("web_search_call".equals(output.path("type").asText())) {
        var action = output.path("action");
        for (var source : action.path("sources")) sources.add(source.path("url").asText());
        if (action.has("url")) sources.add(action.path("url").asText());
      }
      if ("message".equals(output.path("type").asText()))
        for (var part : output.path("content")) {
          if ("output_text".equals(part.path("type").asText())) text = part.path("text").asText();
          for (var citation : part.path("annotations"))
            if ("url_citation".equals(citation.path("type").asText()))
              sources.add(citation.path("url").asText());
        }
    }
    var parsed =
        json.readTree(
            text.strip().replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", ""));
    if (parsed == null || !parsed.path("results").isArray()) {
      fail(id);
      return;
    }
    var options = new ArrayList<List<String>>();
    var seen = new HashSet<String>();
    for (var candidate : parsed.path("results")) {
      String name = candidate.path("name").asText("").strip(),
          summary = candidate.path("summary").asText("").strip(),
          url = candidate.path("source").asText("").strip();
      if (!sources.contains(url)
          || !url.matches("https?://[^\\s]+")
          || name.isBlank()
          || summary.isBlank()
          || name.length() > 150
          || summary.length() > 600
          || !seen.add(name.toLowerCase(Locale.ROOT))) continue;
      options.add(List.of(name, summary, url));
      if (options.size() == 3) break;
    }
    tx.executeWithoutResult(
        s -> {
          int changed =
              db.update(
                  "update step_search set status=?,remote_id=null where id=? and"
                      + " status='waiting'",
                  options.isEmpty() ? "empty" : "review",
                  id);
          if (changed == 0) return;
          for (int n = 0; n < options.size(); n++) {
            var o = options.get(n);
            db.update(
                "insert into research_result values(?,?,?,?,?)",
                id,
                n,
                o.get(0),
                o.get(1),
                o.get(2));
          }
        });
  }
}
