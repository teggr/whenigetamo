package life.fmy;

import static org.assertj.core.api.Assertions.*;

import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(
    properties = {"spring.security.user.password=test-only", "spring.ai.model.chat=none"})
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
  void dismissedProposalSurvivesReopenAndFinishingOnlyAction() {
    long id = tasks.create(key(), "Maybe play golf");
    int rev = tasks.revision(tasks.task(id));
    var work = new Suggestions.Work(id, rev, "{}", Set.of());
    suggestions.save(
        work,
        new Suggestions.Proposed("add-action", "Ask James?", "Availability is open", List.of()));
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
            "add-action", "Who needs a ticket?", "Times already researched", List.of());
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
            "add-action", "Who needs a ticket?", "Times already researched", List.of());
    suggestions.save(w, p);
    change(id, "edit", Map.of("text", "Ask our side", "feedback", "Too vague"));
    suggestions.save(w, p);
    assertThat(tasks.proposal(id, w.revision()))
        .containsEntry("status", "edit")
        .containsEntry("feedback", "Too vague");
    assertThat(tasks.proposal(id, w.revision() + 1)).isEmpty();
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
