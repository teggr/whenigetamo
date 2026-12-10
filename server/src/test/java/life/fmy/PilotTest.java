package life.fmy;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@AutoConfigureMockMvc
@SpringBootTest(properties = "spring.ai.model.chat=none")
class PilotTest {
  static final Path dir;

  static {
    try {
      dir = Files.createTempDirectory("fmy-test-");
    } catch (Exception e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  @DynamicPropertySource
  static void config(DynamicPropertyRegistry r) {
    r.add("spring.datasource.url", () -> "jdbc:sqlite:" + dir.resolve("test.sqlite"));
    r.add("FMY_BACKUPS", () -> dir.resolve("backups").toString());
  }

  @Autowired MockMvc web;

  @Test
  void researchPublishesConsultedSourcesAndIgnoresLateCancelledResults() throws Exception {
    var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
    var worker = new StepResearch(tasks.jdbc(), tx, mapper, "", "test", "http://localhost");
    long task = tasks.create(key(), "Garage source test");
    tasks.addItem(task, "Compare sources?", "", null);
    String id = key();
    tasks
        .jdbc()
        .update(
            "insert into step_search(id,task,query,status,item_id) values(?,?,?,'waiting',(select"
                + " id from item where task=?))",
            id,
            task,
            "York",
            task);
    var sourced =
        Map.of(
            "name",
            "Verified Garage",
            "location",
            "York",
            "summary",
            "Bodywork",
            "source",
            "https://example.org/bodywork");
    var unverified =
        Map.of(
            "name",
            "Unsourced Garage",
            "location",
            "York",
            "summary",
            "Bodywork",
            "source",
            "https://example.org/unvisited");
    String reply = mapper.writeValueAsString(Map.of("results", List.of(sourced, unverified)));
    var response =
        mapper.valueToTree(
            Map.of(
                "output",
                List.of(
                    Map.of(
                        "type",
                        "web_search_call",
                        "action",
                        Map.of("sources", List.of(Map.of("url", sourced.get("source"))))),
                    Map.of(
                        "type",
                        "message",
                        "content",
                        List.of(Map.of("type", "output_text", "text", reply))))));
    worker.publish(id, response);
    assertThat(tasks.research().options(id)).hasSize(1);
    assertThat(tasks.research().latest(task)).containsEntry("status", "review");
    tasks.research().cancel(task);
    String second = key();
    tasks
        .jdbc()
        .update(
            "insert into step_search(id,task,query,status,item_id) values(?,?,?,'waiting',(select"
                + " id from item where task=?))",
            second,
            task,
            "Leeds",
            task);
    tasks.research().cancel(task);
    worker.publish(second, response);
    assertThat(tasks.research().options(second)).isEmpty();
    assertThat(tasks.research().latest(task)).containsEntry("status", "cancelled");
  }

  @Test
  void researchBelongsToTheCurrentStep() {
    long id = tasks.create(key(), "Get a garage repair estimate");
    Tasks local = new Tasks(tasks.jdbc(), tasks.clock());
    local.chatProvider = "openai";
    assertThat(local.actions(id, local.task(id))).doesNotContainKey("research-proposal-1");
    suggestions.save(
        new Suggestions.Work(id, 1, "{}", Set.of()),
        new Suggestions.Proposed(
            "add-action",
            "Which museum has suitable exhibits?",
            "Compare collections",
            List.of(),
            List.of(),
            "Find museums in York"));
    assertThat(local.actions(id, local.task(id))).containsKey("research-proposal-1");
    String first = key();
    int rev = tasks.revision(tasks.task(id));
    local.change(id, rev, "research-proposal-1", Map.of("query", "Leeds"), first, "search");
    local.change(id, rev, "research-proposal-1", Map.of("query", "Leeds"), first, "search");
    var old = local.research.latest(id);
    assertThat(old).containsEntry("status", "waiting");
    local.change(id, ++rev, "cancel-research", Map.of(), key(), "cancel");
    assertThat(local.research.latest(id)).containsEntry("status", "cancelled");
    local.change(
        id, ++rev, "research-item-" + old.get("item_id"), Map.of("query", "York"), key(), "again");
    var job = local.research.latest(id);
    assertThat(job.get("id")).isNotEqualTo(old.get("id"));
    tasks
        .jdbc()
        .update(
            "insert into research_result values(?,0,'Test"
                + " Museum','Art collection','https://example.org')",
            job.get("id"));
    tasks.jdbc().update("update step_search set status='review' where id=?", job.get("id"));
    assertThat(local.actions(id, local.task(id))).containsKey("pick-result-0");
    String pick = key();
    local.change(id, ++rev, "pick-result-0", Map.of(), pick, "choose");
    local.change(id, rev, "pick-result-0", Map.of(), pick, "choose");
    assertThat(local.research.latest(id)).isEmpty();
    assertThat(local.actions(id, local.task(id)))
        .doesNotContainKeys("research-item-" + old.get("item_id"), "pick-result-0");
    assertThat(local.items(id).get(0)).containsEntry("done", 1);
    assertThat(local.items(id).get(0).get("recorded_answer").toString())
        .contains("Test Museum", "https://example.org");
    assertThat(local.task(id)).containsEntry("state", "open");
  }

  @Test
  void completingAnAcceptedStepRetiresItsActiveSearch() {
    long id = tasks.create(key(), "Plan a museum visit");
    var local = new Tasks(tasks.jdbc(), tasks.clock());
    local.chatProvider = "openai";
    suggestions.save(
        new Suggestions.Work(id, 1, "{}", Set.of()),
        new Suggestions.Proposed(
            "add-action",
            "Which museum should I visit?",
            "Compare exhibits",
            List.of(),
            List.of(),
            "Museums in York"));
    local.change(id, 1, "accept", Map.of(), key(), "accept");
    Object item = local.items(id).get(0).get("id");
    local.change(
        id, 2, "research-item-" + item, Map.of("query", "Museums in York"), key(), "start");
    local.change(id, 3, "finish-" + item, Map.of(), key(), "finish");
    assertThat(local.research.latest(id)).isEmpty();
    assertThat(local.actions(id, local.task(id)))
        .doesNotContainKeys("research-item-" + item, "cancel-research");
    assertThat(
            tasks
                .jdbc()
                .queryForObject(
                    "select status from step_search where item_id=?", String.class, item))
        .isEqualTo("cancelled");
  }

  @Test
  void localPagesAndApiOpenWithoutAnAccount() throws Exception {
    web.perform(get("/api/tasks")).andExpect(status().isOk());
    web.perform(get("/documents/1")).andExpect(status().isOk());
    web.perform(get("/review")).andExpect(status().isOk());
    web.perform(get("/login")).andExpect(redirectedUrl("/"));
  }

  @Autowired Tasks tasks;
  @Autowired Api api;
  @Autowired Suggestions suggestions;
  @Autowired Backups backups;
  @Autowired TransactionTemplate tx;

  String key() {
    return UUID.randomUUID().toString();
  }

  void change(long id, String name, Map<String, String> input) {
    String key = key();
    tasks.change(id, tasks.revision(tasks.task(id)), name, input, key, Api.digest(key));
  }

  @Test
  void answerAcceptedQuestionOnceAndKeepGoalOpen() {
    long id = tasks.create(key(), "Arrange a garage quote");
    String question = "Would you like to call a garage?";
    suggestions.save(
        new Suggestions.Work(id, 1, "{}", Set.of()),
        new Suggestions.Proposed(
            "add-action",
            question,
            "Arrange a quote",
            List.of(),
            List.of("Call the garage", "Ask by email"),
            ""));
    change(id, "accept", Map.of());
    assertThat(tasks.items(id).get(0)).containsEntry("answers", "Call the garage\nAsk by email");
    String command = "answer-" + tasks.items(id).get(0).get("id");
    int revision = tasks.revision(tasks.task(id));
    String requestKey = key();
    for (int i = 0; i < 2; i++)
      tasks.change(
          id, revision, command, Map.of("text", "Ask by email instead"), requestKey, "answer-hash");
    assertThat(tasks.task(id)).containsEntry("state", "open");
    assertThat(tasks.items(id).get(0))
        .containsEntry("done", 1)
        .containsEntry("recorded_answer", "Ask by email instead");
    assertThat(
            tasks.jdbc().queryForList("select text from evidence where task=?", String.class, id))
        .containsExactly(question + " — Ask by email instead");
    assertThat(tasks.actions(id, tasks.task(id))).doesNotContainKey(command);
    assertThat(tasks.proposal(id, revision + 1)).containsEntry("status", "queued");
  }

  @Test
  void deleteRemovesDroppedTaskContentAndAllowsSafeRetry() throws Exception {
    String title = "Deletion test task";
    String captureKey = key();
    long id = tasks.create(captureKey, title);
    change(id, "note", Map.of("text", "Attachment"));
    change(id, "action", Map.of("text", "Next step"));
    change(id, "dropped", Map.of());
    String rev = Integer.toString(tasks.revision(tasks.task(id)));
    String deleteKey = key();
    assertThatThrownBy(() -> api.update(id, "delete", "1", deleteKey, Map.of()))
        .isInstanceOf(ResponseStatusException.class);
    assertThat(api.detail(id).get("_templates").toString()).contains("Delete task");
    for (int attempt = 0; attempt < 2; attempt++)
      assertThat(api.update(id, "delete", rev, deleteKey, Map.of()).toString())
          .doesNotContain(title);
    assertThat(tasks.create(captureKey, title)).isEqualTo(id);
    assertThatThrownBy(() -> api.detail(id)).isInstanceOf(ResponseStatusException.class);
    for (String table : List.of("item", "history", "evidence", "proposal"))
      assertThat(
              tasks
                  .jdbc()
                  .queryForObject(
                      "select count(*) from " + table + " where task=?", Integer.class, id))
          .isZero();
  }

  @Test
  void dismissedProposalSurvivesReopenAndFinishingOnlyAction() {
    long id = tasks.create(key(), "Maybe play golf");
    int rev = tasks.revision(tasks.task(id));
    var work = new Suggestions.Work(id, rev, "{}", Set.of());
    suggestions.save(
        work,
        new Suggestions.Proposed(
            "add-action",
            "Ask James?",
            "Availability is open",
            List.of(),
            List.of("Yes", "No"),
            ""));
    change(id, "dismiss", Map.of("feedback", "Later"));
    assertThat(tasks.proposal(id, rev)).containsEntry("status", "dismiss");
    assertThat(api.detail(id))
        .containsEntry("original", "Maybe play golf")
        .containsEntry("state", "open");
    assertThat(tasks.proposal(id, rev + 1)).isEmpty();
    change(id, "action", Map.of("text", "Ask James"));
    change(id, "finish-" + tasks.items(id).get(0).get("id"), Map.of());
    assertThat(api.detail(id)).containsEntry("state", "open");
  }

  @Test
  void dueHandoffRisesOnLondonMidnight() {
    long id = tasks.create(key(), "Follow up with engineer");
    change(
        id,
        "handoff",
        Map.of("owner", "Engineer", "text", "Service appointment", "day", "2026-07-02"));
    var zone = java.time.ZoneId.of("Europe/London");
    var before = new Tasks(tasks.jdbc(), Clock.fixed(Instant.parse("2026-07-01T22:59:59Z"), zone));
    var after = new Tasks(tasks.jdbc(), Clock.fixed(Instant.parse("2026-07-01T23:00:00Z"), zone));
    var env = new org.springframework.mock.env.MockEnvironment();
    for (var state : List.of(before, after)) {
      var feed = new Api(state, new com.fasterxml.jackson.databind.ObjectMapper(), env).list();
      var embedded = (Map<?, ?>) feed.get("_embedded");
      var list = (List<?>) embedded.get("tasks");
      var row =
          list.stream()
              .map(r -> (Map<?, ?>) r)
              .filter(r -> ((Number) r.get("id")).longValue() == id)
              .findFirst()
              .orElseThrow();
      assertThat(row.get("rank")).isEqualTo(state == before ? 2 : 0);
    }
  }

  @Test
  void tentativeGoalAndReplay() {
    String key = key();
    long id = tasks.create(key, "Golf next weekend?");
    assertThat(tasks.create(key, "Golf next weekend?")).isEqualTo(id);
    String actionKey = key();
    for (int attempt = 0; attempt < 2; attempt++)
      tasks.change(id, 1, "action", Map.of("text", "Ask James"), actionKey, "hash");
    assertThat(tasks.items(id)).hasSize(1);
    assertThatThrownBy(
            () -> tasks.change(id, 1, "goal", Map.of("text", "Old edit"), key(), "other"))
        .isInstanceOf(ResponseStatusException.class);
    change(id, "finish-" + tasks.items(id).get(0).get("id"), Map.of());
    assertThat(tasks.task(id))
        .containsEntry("state", "open")
        .containsEntry("original", "Golf next weekend?");
  }

  @Test
  void realTasks() {
    change(1, "finish-" + tasks.items(1).get(0).get("id"), Map.of());
    assertThat(tasks.items(1))
        .anySatisfy(
            i ->
                assertThat(i)
                    .containsEntry("text", "Arrange presents before the visit")
                    .containsEntry("done", 0));
    change(
        2,
        "handoff",
        Map.of("owner", "Builder", "text", "Signed declaration", "day", "2026-12-01"));
    change(2, "action", Map.of("text", "Fill contact details"));
    change(2, "action", Map.of("text", "Receive certificate"));
    var items = tasks.items(2);
    change(2, "finish-" + items.get(items.size() - 1).get("id"), Map.of());
    assertThat(tasks.items(2))
        .anySatisfy(i -> assertThat(i).containsEntry("owner", "Builder").containsEntry("done", 0));
    assertThat(api.list().toString()).contains("Follow up with Builder");
  }

  @Test
  void eligibleContextAndLateResult() {
    long id = tasks.create(key(), "Private material test");
    change(id, "note", Map.of("text", "never export this", "private", "true"));
    change(id, "decision", Map.of("text", "Agreed weekend"));
    change(id, "note", Map.of("text", "api_key=privatekey123"));
    tasks
        .jdbc()
        .update(
            "insert into evidence(task,text,private,file,filename) values(?,?,1,?,?)",
            id,
            "entire form",
            new byte[] {1, 2},
            "private.pdf");
    var w =
        tx.execute(
            s -> {
              tasks
                  .jdbc()
                  .update(
                      "update proposal set status='skipped' where task<>? and status='queued'", id);
              return suggestions.next();
            });
    assertThat(w.payload())
        .contains("Agreed weekend", "[redacted]")
        .doesNotContain("entire form", "never export", "privatekey123");
    var rest = org.springframework.web.client.RestClient.builder();
    var transport = org.springframework.test.web.client.MockRestServiceServer.bindTo(rest).build();
    var reply =
        new Suggestions.Proposed(
            "add-action",
            "Who needs a ticket?",
            "Times already researched",
            List.of(),
            List.of("Everyone", "Adults only"),
            "");
    String result;
    try {
      var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
      result =
          mapper.writeValueAsString(
              Map.of(
                  "choices",
                  List.of(
                      Map.of(
                          "index",
                          0,
                          "finish_reason",
                          "stop",
                          "message",
                          Map.of(
                              "role", "assistant", "content", mapper.writeValueAsString(reply))))));
    } catch (Exception e) {
      throw new AssertionError(e);
    }
    transport
        .expect(
            org.springframework.test.web.client.match.MockRestRequestMatchers.method(
                org.springframework.http.HttpMethod.POST))
        .andExpect(
            req -> {
              String outbound =
                  ((org.springframework.mock.http.client.MockClientHttpRequest) req)
                      .getBodyAsString();
              assertThat(outbound)
                  .contains("Agreed weekend")
                  .doesNotContain("privatekey123", "entire form", "never export");
            })
        .andRespond(
            org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                result, org.springframework.http.MediaType.APPLICATION_JSON));
    var connection =
        org.springframework.ai.openai.api.OpenAiApi.builder()
            .apiKey("test-only")
            .restClientBuilder(rest)
            .build();
    var model =
        org.springframework.ai.openai.OpenAiChatModel.builder().openAiApi(connection).build();
    var factory = new org.springframework.beans.factory.support.DefaultListableBeanFactory();
    factory.registerSingleton("testModel", model);
    new Suggestions(
            tasks,
            tx,
            new com.fasterxml.jackson.databind.ObjectMapper(),
            factory.getBeanProvider(org.springframework.ai.chat.model.ChatModel.class))
        .poll();
    transport.verify();
    assertThat(tasks.proposal(id, w.revision())).containsEntry("status", "ready");
    var p =
        new Suggestions.Proposed(
            "add-action",
            "Who needs a ticket?",
            "Times already researched",
            List.of(),
            List.of("Everyone", "Adults only"),
            "");
    suggestions.save(w, p);
    change(id, "edit", Map.of("text", "Ask our side", "feedback", "Too vague"));
    suggestions.save(w, p);
    assertThat(tasks.proposal(id, w.revision()))
        .containsEntry("status", "edit")
        .containsEntry("feedback", "Too vague");
    assertThat(tasks.proposal(id, w.revision() + 1)).isEmpty();
    assertThat(tasks.items(id))
        .anySatisfy(
            item ->
                assertThat(item)
                    .containsEntry("text", "Ask our side")
                    .containsEntry("answers", ""));
    assertThat(api.list().toString()).contains("Ask our side");
  }

  @Test
  void snapshotRestores() throws Exception {
    long id = tasks.create(key(), "Backup test");
    byte[] file = {1, 2, 3};
    tasks
        .jdbc()
        .update(
            "insert into evidence(task,text,private,file) values(?,'private PDF',1,?)", id, file);
    Path destination = Files.createTempDirectory(dir, "snapshot-");
    new Backups(tasks.jdbc(), tasks.clock(), destination).daily();
    Path copy = Files.createTempFile(dir, "restored-", ".sqlite");
    try (var paths = Files.list(destination)) {
      Files.copy(paths.findFirst().orElseThrow(), copy, StandardCopyOption.REPLACE_EXISTING);
    }
    try (var conn = DriverManager.getConnection("jdbc:sqlite:" + copy);
        var st = conn.createStatement();
        var rs =
            st.executeQuery(
                "select goal,event,file from task join history on task.id=history.task join"
                    + " evidence on task.id=evidence.task where task.id="
                    + id)) {
      assertThat(rs.next()).isTrue();
      assertThat(rs.getString(1)).isEqualTo("Backup test");
      assertThat(rs.getString(2)).contains("Captured");
      assertThat(rs.getBytes(3)).isEqualTo(file);
    }
  }
}
