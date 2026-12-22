package life.fmy.feedback;

import static j2html.TagCreator.*;
import static life.fmy.platform.web.PilotPage.*;

import io.github.wimdeblauwe.htmx.spring.boot.mvc.HtmxRequest;
import java.util.*;
import life.fmy.platform.web.PilotPage;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.View;

@Controller
@RequestMapping("/review")
class FeedbackController {
  final Feedback feedback;

  FeedbackController(Feedback feedback) {
    this.feedback = feedback;
  }

  @GetMapping(produces = "text/html")
  @ResponseBody
  String page(CsrfToken csrf) {
    var content =
        div(
            back(),
            h1("Pilot feedback"),
            post("/review", csrf)
                .with(
                    label(
                        text("What happened?"),
                        select(
                                option("Forgot to open the app"),
                                option("Missed a capture"),
                                option("Priority felt wrong"),
                                option("Other feedback"))
                            .withName("kind")),
                    label(
                        text("Details"),
                        textarea()
                            .isRequired()
                            .attr("maxlength", "32000")
                            .attr("rows", "3")
                            .withName("text")),
                    button("Save feedback")),
            h2("Observations"));
    var observations = feedback.observations();
    if (observations.isEmpty()) content.with(p("No observations yet.").withClass("empty"));
    for (var r : observations)
      content.with(
          article(
              b(r.get("kind").toString()), text(" · " + r.get("at")), p(r.get("text").toString())));
    content.with(h2("Suggestion reviews"));
    var reviews = feedback.reviews();
    if (reviews.isEmpty()) content.with(p("No suggestion reviews yet.").withClass("empty"));
    for (var r : reviews)
      content.with(
          article(
              h3(r.get("goal").toString()),
              p(Objects.toString(r.get("action"), "")),
              p(Objects.toString(r.get("reason"), "")),
              p(
                  "Revision "
                      + r.get("revision")
                      + " · "
                      + r.get("status")
                      + " · "
                      + Objects.toString(r.get("correction"), "")),
              p(Objects.toString(r.get("feedback"), ""))));
    return PilotPage.page("Pilot feedback", content);
  }

  @PostMapping
  View add(
      HtmxRequest hx,
      @RequestParam UUID key,
      @RequestParam String kind,
      @RequestParam String text) {
    feedback.record(key, kind, text);
    return redirect(hx, "/review");
  }
}
