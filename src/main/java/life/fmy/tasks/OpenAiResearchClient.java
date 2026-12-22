package life.fmy.tasks;

import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
final class OpenAiResearchClient implements ResearchProvider {
  private final ObjectMapper json;
  private final String key, model, endpoint;
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

  OpenAiResearchClient(
      ObjectMapper json,
      @Value("${spring.ai.openai.api-key:}") String key,
      @Value("${spring.ai.openai.chat.options.model}") String model,
      @Value("${spring.ai.openai.base-url:https://api.openai.com}") String base) {
    this.json = json;
    this.key = key;
    this.model = model;
    this.endpoint = base.replaceAll("/+$", "") + "/v1/responses";
  }

  public boolean configured() {
    return !key.isBlank();
  }

  public Reply start(String query, String id) throws IOException, InterruptedException {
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
    body.put("input", json.writeValueAsString(Map.of("question", query)));
    var response = request("", body, id);
    String remote =
        response.statusCode() / 100 == 2 ? document(response.body()).path("id").asText() : "";
    return new Reply(outcome(response.statusCode()), remote, "", List.of());
  }

  public Reply read(String remote, String id) throws IOException, InterruptedException {
    var response =
        request("/" + remote + "?include%5B%5D=web_search_call.action.sources", null, id);
    if (response.statusCode() / 100 != 2)
      return new Reply(outcome(response.statusCode()), remote, "", List.of());
    JsonNode result = document(response.body());
    String status = result.path("status").asText();
    return new Reply(
        outcome(response.statusCode()),
        remote,
        status,
        status.equals("completed") ? findings(result) : List.of());
  }

  public Outcome cancel(String remote, String id) throws IOException, InterruptedException {
    int status = request("/" + remote + "/cancel", Map.of(), id + "-cancel").statusCode();
    return Set.of(400, 404, 409).contains(status) ? Outcome.SUCCESS : outcome(status);
  }

  static Outcome outcome(int status) {
    if (status / 100 == 2) return Outcome.SUCCESS;
    return status == 429 || status / 100 == 5 ? Outcome.RETRY : Outcome.FAILED;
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

  private JsonNode document(String body) throws InvalidResult {
    try {
      var result = json.readTree(body);
      if (result == null) throw new InvalidResult("Empty research response");
      return result;
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new InvalidResult("Invalid research response");
    }
  }

  List<Finding> findings(JsonNode result) throws IOException {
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
    JsonNode parsed;
    try {
      parsed =
          json.readTree(
              text.strip().replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", ""));
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new InvalidResult("Invalid research results");
    }
    if (parsed == null || !parsed.path("results").isArray()) {
      throw new InvalidResult("Invalid research result");
    }
    var options = new ArrayList<Finding>();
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
      options.add(new Finding(name, summary, url));
      if (options.size() == 3) break;
    }
    return options;
  }
}
