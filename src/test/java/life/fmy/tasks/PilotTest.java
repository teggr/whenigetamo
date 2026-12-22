package life.fmy.tasks;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import life.fmy.Pilot;
import life.fmy.attention.AttentionQuery;
import life.fmy.platform.persistence.Backups;
import life.fmy.shared.ApplicationError;
import life.fmy.shared.CommandFingerprint;
import life.fmy.suggestions.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfigureMockMvc
@SpringBootTest(classes = Pilot.class, properties = "spring.ai.model.chat=none")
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
    var provider = new OpenAiResearchClient(mapper, "", "test", "http://localhost");
    var worker = new StepResearch(researchStore, tx, provider);
    long task = tasks.create(key(), "Garage source test");
    tasks.addItem(task, "Compare sources?", "", null);
    String id = key();
    db.update(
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
    worker.publish(id, provider.findings(response));
    assertThat(tasks.research().options(id)).hasSize(1);
    assertThat(tasks.research().latest(task)).containsEntry("status", "review");
    tasks.research().cancel(task);
    String second = key();
    db.update(
        "insert into step_search(id,task,query,status,item_id) values(?,?,?,'waiting',(select"
            + " id from item where task=?))",
        second,
        task,
        "Leeds",
        task);
    tasks.research().cancel(task);
    worker.publish(second, provider.findings(response));
    assertThat(tasks.research().options(second)).isEmpty();
    assertThat(tasks.research().latest(task)).containsEntry("status", "cancelled");
  }

  @Test
  void researchBelongsToTheCurrentStep() throws Exception {
    long id = tasks.create(key(), "Get a garage repair estimate");
    Tasks local = new Tasks(new TaskStore(db), clock, researchStore);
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
    var path = "/tasks/" + id;
    var waiting =
        web.perform(get(path))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(waiting).contains("Waiting for the assistant", "Cancel search", "Leeds", "every 3s");
    var old = local.research.latest(id);
    assertThat(old).containsEntry("status", "waiting");
    local.change(id, ++rev, "cancel-research", Map.of(), key(), "cancel");
    assertThat(local.research.latest(id)).containsEntry("status", "cancelled");
    local.change(
        id, ++rev, "research-item-" + old.get("item_id"), Map.of("query", "York"), key(), "again");
    var job = local.research.latest(id);
    assertThat(job.get("id")).isNotEqualTo(old.get("id"));
    db.update(
        "insert into research_result values(?,0,'Test"
            + " Museum','Art collection','https://example.org')",
        job.get("id"));
    db.update("update step_search set status='review' where id=?", job.get("id"));
    assertThat(local.actions(id, local.task(id))).containsKey("pick-result-0");
    web.perform(get(path + "/decision").header("HX-Request", "true").param("rev", "" + rev))
        .andExpect(header().string("HX-Refresh", "true"));
    var results =
        web.perform(
                get(path + "/decision").header("HX-Request", "true").param("rev", "" + (rev + 1)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(results)
        .contains(
            "Ready for your review", "https://example.org", "Choose Test Museum", "Discard results")
        .doesNotContain("every 3s");
    String pick = key();
    local.change(id, ++rev, "pick-result-0", Map.of(), pick, "choose");
    local.change(id, rev, "pick-result-0", Map.of(), pick, "choose");
    assertThat(local.research.latest(id)).isEmpty();
    assertThat(local.actions(id, local.task(id)))
        .doesNotContainKeys("research-item-" + old.get("item_id"), "pick-result-0");
    var chosen = web.perform(get(path)).andReturn().getResponse().getContentAsString();
    assertThat(chosen)
        .contains("Answered: Test Museum")
        .doesNotContain("Discard results", "Choose Test Museum");
    assertThat(local.items(id).get(0)).containsEntry("done", 1);
    assertThat(local.items(id).get(0).get("recorded_answer").toString())
        .contains("Test Museum", "https://example.org");
    assertThat(local.task(id)).containsEntry("state", "open");
  }

  @Test
  void completingAnAcceptedStepRetiresItsActiveSearch() {
    long id = tasks.create(key(), "Plan a museum visit");
    var local = new Tasks(new TaskStore(db), clock, researchStore);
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
            db.queryForObject("select status from step_search where item_id=?", String.class, item))
        .isEqualTo("cancelled");
  }

  @Test
  void localPagesAndApiOpenWithoutAnAccount() throws Exception {
    web.perform(get("/api/tasks")).andExpect(status().isOk());
    web.perform(get("/documents/1")).andExpect(status().isOk());
    web.perform(get("/review")).andExpect(status().isOk());
    web.perform(get("/login")).andExpect(redirectedUrl("/"));
  }

  @Autowired org.springframework.jdbc.core.JdbcTemplate db;
  @Autowired Clock clock;
  @Autowired ResearchStore researchStore;
  @Autowired Tasks tasks;
  @Autowired TaskController api;
  @Autowired Suggestions suggestions;
  @Autowired Backups backups;
  @Autowired TransactionTemplate tx;

  String key() {
    return UUID.randomUUID().toString();
  }

  void change(long id, String name, Map<String, String> input) {
    String key = key();
    tasks.change(
        id, tasks.revision(tasks.task(id)), name, input, key, CommandFingerprint.digest(key));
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
    assertThat(db.queryForList("select text from evidence where task=?", String.class, id))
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
        .isInstanceOf(ApplicationError.class);
    assertThat(api.detail(id).get("_templates").toString()).contains("Delete task");
    for (int attempt = 0; attempt < 2; attempt++)
      assertThat(api.update(id, "delete", rev, deleteKey, Map.of()).toString())
          .doesNotContain(title);
    assertThat(tasks.create(captureKey, title)).isEqualTo(id);
    assertThatThrownBy(() -> api.detail(id)).isInstanceOf(ApplicationError.class);
    for (String table : List.of("item", "history", "evidence", "proposal"))
      assertThat(
              db.queryForObject(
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
    var before =
        new Tasks(
            new TaskStore(db),
            Clock.fixed(Instant.parse("2026-07-01T22:59:59Z"), zone),
            researchStore);
    var after =
        new Tasks(
            new TaskStore(db),
            Clock.fixed(Instant.parse("2026-07-01T23:00:00Z"), zone),
            researchStore);
    for (var state : List.of(before, after)) {
      var feed =
          new TaskController(
                  state,
                  new TaskQueries(state),
                  new AttentionQuery(new TaskQueries(state), state.clock),
                  new com.fasterxml.jackson.databind.ObjectMapper())
              .list();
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
        .isInstanceOf(ApplicationError.class);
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
    db.update(
        "insert into evidence(task,text,private,file,filename) values(?,?,1,?,?)",
        id,
        "entire form",
        new byte[] {1, 2},
        "private.pdf");
    var w =
        tx.execute(
            s -> {
              db.update(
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
            new SuggestionQueue(tasks),
            new com.fasterxml.jackson.databind.ObjectMapper(),
            TestSuggestionGenerators.openAi(
                factory.getBeanProvider(org.springframework.ai.chat.model.ChatModel.class)))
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
    db.update("insert into evidence(task,text,private,file) values(?,'private PDF',1,?)", id, file);
    Path destination = Files.createTempDirectory(dir, "snapshot-");
    new Backups(db, clock, destination).daily();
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

  @Test
  void listServesHtmlAndFiltersOnlyTheHtmxFragment() throws Exception {
    var today = LocalDate.now(clock).toString();
    long id = tasks.create(key(), "Inspect <garden> & tools");
    change(id, "handoff", Map.of("text", "Spade", "owner", "Garden club", "day", today));
    var full =
        web.perform(get("/"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(full)
        .contains(
            "htmx.min.js",
            "hx-get=\"/matches\"",
            "Inspect &lt;garden&gt; &amp; tools",
            "Follow up today",
            "task due");
    var fragment =
        web.perform(
                get("/matches")
                    .header("HX-Request", "true")
                    .param("day", today)
                    .param("q", "garden club"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(fragment)
        .contains("Show all tasks", "/tasks/" + id, "Spade")
        .doesNotContain("<html", "Visit family over Christmas");
    web.perform(
            get("/matches")
                .header("HX-Request", "true")
                .param("day", LocalDate.now(clock).plusDays(1).toString())
                .param("q", "garden club"))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("No tasks match.")));
  }

  @Test
  void browserFormUsesRenderedCsrfTokenAndOneReceiptPerEdit() throws Exception {
    var capture = web.perform(get("/tasks/new")).andExpect(status().isOk()).andReturn();
    var html = capture.getResponse().getContentAsString();
    var session =
        (org.springframework.mock.web.MockHttpSession) capture.getRequest().getSession(false);
    String csrf = field(html, "_csrf"), key = field(html, "key");
    web.perform(post("/tasks").param("text", "Not allowed").param("key", key))
        .andExpect(status().isForbidden());
    String path =
        web.perform(
                post("/tasks")
                    .session(session)
                    .param("_csrf", csrf)
                    .param("key", key)
                    .param("text", "Clean the shed")
                    .header("HX-Request", "true"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getHeader("HX-Redirect");
    assertThat(path).startsWith("/tasks/");
    var task =
        web.perform(get(path).session(session)).andReturn().getResponse().getContentAsString();
    assertThat(task).contains("Clean the shed", "Attachments", "History", "Delete task", "Backups");
    String edit = key();
    for (int i = 0; i < 2; i++)
      web.perform(
              post(path + "/goal")
                  .session(session)
                  .param("_csrf", field(task, "_csrf"))
                  .param("key", edit)
                  .param("rev", "1")
                  .param("text", "Make room"))
          .andExpect(redirectedUrl(path));
    web.perform(
            post(path + "/goal")
                .session(session)
                .param("_csrf", csrf)
                .param("key", key())
                .param("rev", "1")
                .param("text", "Outdated")
                .header("HX-Request", "true"))
        .andExpect(status().isConflict())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Task changed")));
    var updated = web.perform(get(path)).andReturn().getResponse().getContentAsString();
    assertThat(updated).contains("Clean the shed", "Make room").doesNotContain("Outdated");
    assertThat(field(updated, "rev")).isEqualTo("2");
    web.perform(
            post(path + "/delete")
                .session(session)
                .param("_csrf", csrf)
                .param("key", key())
                .param("rev", "2")
                .header("HX-Request", "true"))
        .andExpect(header().string("HX-Redirect", "/"));
    web.perform(get(path)).andExpect(status().isNotFound());
  }

  private String field(String html, String name) {
    var field =
        java.util.regex.Pattern.compile("name=\"" + name + "\" value=\"([^\"]+)\"").matcher(html);
    assertThat(field.find()).as(name).isTrue();
    return field.group(1);
  }

  @Test
  void decisionFragmentAdvancesFromPendingToPlanAndRecordedAnswer() throws Exception {
    long id = tasks.create(key(), "Plan a visit");
    String path = "/tasks/" + id;
    var local = new Tasks(new TaskStore(db), clock, researchStore);
    local.chatProvider = "openai";
    var page = new TaskPageController(local, new TaskQueries(local));
    var token = new org.springframework.security.web.csrf.DefaultCsrfToken("csrf", "_csrf", "test");
    assertThat(page.show(id, "overview", token))
        .contains("Suggestion pending", path + "/decision?rev=1", "every 3s");
    suggestions.save(
        new Suggestions.Work(id, 1, "{}", Set.of()),
        new Suggestions.Proposed(
            "add-action",
            "Would you like to call a museum?",
            "Choose a plan",
            List.of(),
            List.of("Call the museum", "No"),
            "Find museums in York"));
    assertThat(page.show(id, "overview", token))
        .contains("Research this step", "Find museums in York");
    var ready =
        web.perform(get(path + "/decision").header("HX-Request", "true").param("rev", "1"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(ready)
        .contains("Call the museum", "Accept suggestion")
        .doesNotContain("<html", "Suggestion pending");
    change(id, "accept", Map.of());
    var question = web.perform(get(path)).andReturn().getResponse().getContentAsString();
    assertThat(question)
        .contains("Do you need help taking this step?", "Other", "I can take it from here");
    change(id, "answer-" + tasks.items(id).get(0).get("id"), Map.of("text", "Call the museum"));
    web.perform(get(path))
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("Answered: Call the museum")));
  }

  record Browser(
      org.springframework.mock.web.MockHttpSession session, String header, String token) {}

  Browser browser() throws Exception {
    var response = web.perform(get("/api")).andReturn();
    var root =
        new com.fasterxml.jackson.databind.ObjectMapper()
            .readTree(response.getResponse().getContentAsString());
    return new Browser(
        (org.springframework.mock.web.MockHttpSession) response.getRequest().getSession(false),
        root.path("csrfHeader").asText(),
        root.path("csrfToken").asText());
  }

  @Test
  void documentsKeepReplayRevisionHistoryAndEvidenceAtomic() throws Exception {
    long id = tasks.create(key(), "Document transaction test");
    var browser = browser();
    byte[] pdf;
    try (var document = new org.apache.pdfbox.pdmodel.PDDocument();
        var out = new java.io.ByteArrayOutputStream()) {
      document.addPage(new org.apache.pdfbox.pdmodel.PDPage());
      document.save(out);
      pdf = out.toByteArray();
    }
    String uploadKey = key();
    for (int attempt = 0; attempt < 2; attempt++) {
      web.perform(
              org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(
                      "/documents/" + id + "/upload")
                  .file(
                      new org.springframework.mock.web.MockMultipartFile(
                          "file", "private.pdf", "application/pdf", pdf))
                  .param("rev", "1")
                  .param("key", uploadKey)
                  .session(browser.session())
                  .header(browser.header(), browser.token()))
          .andExpect(status().is3xxRedirection());
    }
    assertThat(tasks.revision(tasks.task(id))).isEqualTo(2);
    long doc = db.queryForObject("select id from evidence where task=?", Long.class, id);
    assertThat(db.queryForObject("select count(*) from evidence where task=?", Integer.class, id))
        .isEqualTo(1);
    web.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/documents/" + id + "/999999/excerpt")
                .param("rev", "2")
                .param("key", key())
                .param("text", "Missing document")
                .session(browser.session())
                .header(browser.header(), browser.token()))
        .andExpect(status().isBadRequest());
    web.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/documents/" + id + "/" + doc + "/excerpt")
                .param("rev", "1")
                .param("key", key())
                .param("text", "Stale edit")
                .session(browser.session())
                .header(browser.header(), browser.token()))
        .andExpect(status().isConflict());
    assertThat(tasks.revision(tasks.task(id))).isEqualTo(2);
    assertThat(db.queryForObject("select count(*) from evidence where task=?", Integer.class, id))
        .isEqualTo(1);
    String excerptKey = key();
    for (int attempt = 0; attempt < 2; attempt++) {
      web.perform(
              org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                      "/documents/" + id + "/" + doc + "/excerpt")
                  .param("rev", "2")
                  .param("key", excerptKey)
                  .param("text", "Selected public passage")
                  .session(browser.session())
                  .header(browser.header(), browser.token()))
          .andExpect(status().is3xxRedirection());
    }
    assertThat(tasks.revision(tasks.task(id))).isEqualTo(3);
    assertThat(db.queryForObject("select count(*) from evidence where task=?", Integer.class, id))
        .isEqualTo(2);
    assertThat(db.queryForObject("select count(*) from history where task=?", Integer.class, id))
        .isEqualTo(3);
    assertThat(tasks.proposal(id, 3)).containsEntry("status", "queued");
  }

  @Test
  void failedDocumentExtractionRollsBackTheWholeCommand() throws Exception {
    long id = tasks.create(key(), "Unreadable PDF test");
    var browser = browser();
    web.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(
                    "/documents/" + id + "/upload")
                .file(
                    new org.springframework.mock.web.MockMultipartFile(
                        "file", "broken.pdf", "application/pdf", new byte[] {1, 2, 3}))
                .param("rev", "1")
                .param("key", key())
                .session(browser.session())
                .header(browser.header(), browser.token()))
        .andExpect(status().isBadRequest());
    assertThat(tasks.revision(tasks.task(id))).isEqualTo(1);
    assertThat(db.queryForObject("select count(*) from evidence where task=?", Integer.class, id))
        .isZero();
    assertThat(db.queryForObject("select count(*) from history where task=?", Integer.class, id))
        .isEqualTo(1);
  }

  String researchJob(long task) {
    db.update("update step_search set checked=unixepoch()+3600");
    String id = key();
    tasks.addItem(task, "Which source?", "", null);
    db.update(
        "insert into step_search(id,task,query,status,item_id) values(?,?,?,'waiting',(select id"
            + " from item where task=? order by id desc limit 1))",
        id,
        task,
        "Public museums",
        task);
    return id;
  }

  @Test
  void workerCancelsRemoteRequestWhenCancellationArrivesDuringStart() {
    long task = tasks.create(key(), "Research cancellation race");
    String id = researchJob(task);
    int[] cancelled = {0};
    var provider =
        new ResearchProvider() {
          public boolean configured() {
            return true;
          }

          public Reply start(String query, String requestId) {
            tasks.research().cancel(task);
            return new Reply(Outcome.SUCCESS, "resp_race", "queued", List.of());
          }

          public Reply read(String remote, String requestId) {
            throw new AssertionError("Cancelled work must not be read");
          }

          public Outcome cancel(String remote, String requestId) {
            cancelled[0]++;
            return Outcome.SUCCESS;
          }
        };
    var worker = new StepResearch(researchStore, tx, provider);
    worker.tick();
    assertThat(db.queryForObject("select remote_id from step_search where id=?", String.class, id))
        .isEqualTo("resp_race");
    db.update("update step_search set checked=0 where id=?", id);
    worker.tick();
    assertThat(cancelled[0]).isEqualTo(1);
    assertThat(db.queryForObject("select remote_id from step_search where id=?", String.class, id))
        .isNull();
    assertThat(db.queryForObject("select status from step_search where id=?", String.class, id))
        .isEqualTo("cancelled");
  }

  @Test
  void workerRetriesRateLimitsAndServerErrorsButFailsPermanentErrors() {
    long task = tasks.create(key(), "Research retry policy");
    String id = researchJob(task);
    int[] code = {429};
    var provider =
        new ResearchProvider() {
          public boolean configured() {
            return true;
          }

          public Reply start(String query, String requestId) {
            return new Reply(OpenAiResearchClient.outcome(code[0]), "", "", List.of());
          }

          public Reply read(String remote, String requestId) {
            throw new AssertionError();
          }

          public Outcome cancel(String remote, String requestId) {
            return Outcome.SUCCESS;
          }
        };
    var worker = new StepResearch(researchStore, tx, provider);
    for (int status : List.of(429, 503, 400)) {
      code[0] = status;
      db.update("update step_search set checked=0 where id=?", id);
      worker.tick();
      assertThat(db.queryForObject("select status from step_search where id=?", String.class, id))
          .isEqualTo(status == 400 ? "failed" : "waiting");
    }
  }
}
