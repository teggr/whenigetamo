package life.fmy.attention;

import io.github.wimdeblauwe.htmx.spring.boot.mvc.HxRequest;
import java.time.LocalDate;
import life.fmy.platform.web.PilotPage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

@RestController
class TaskListController {
  private final AttentionQuery query;
  private final boolean ai;

  TaskListController(AttentionQuery query, @Value("${spring.ai.model.chat}") String provider) {
    this.query = query;
    this.ai = "openai".equals(provider);
  }

  @GetMapping(value = "/", produces = "text/html")
  String list(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(required = false) LocalDate day,
      @RequestParam(defaultValue = "0") int month) {
    return PilotPage.page("Task list", new TaskListView(query.list(ai), q, day, month).list());
  }

  @HxRequest
  @GetMapping(value = "/matches", produces = "text/html")
  String matches(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(required = false) LocalDate day,
      @RequestParam(defaultValue = "0") int month) {
    return new TaskListView(query.list(ai), q, day, month).results().render();
  }
}
