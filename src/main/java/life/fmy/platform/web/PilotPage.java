package life.fmy.platform.web;

import static j2html.TagCreator.*;

import io.github.wimdeblauwe.htmx.spring.boot.mvc.HtmxRedirectView;
import io.github.wimdeblauwe.htmx.spring.boot.mvc.HtmxRequest;
import j2html.tags.DomContent;
import j2html.tags.specialized.*;
import java.util.UUID;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.View;
import org.springframework.web.servlet.view.RedirectView;

@Controller
public class PilotPage {
  public static String page(String name, DomContent... content) {
    return document().render()
        + html(
                head(
                    meta().attr("charset", "utf-8"),
                    meta().withName("viewport").withContent("width=device-width, initial-scale=1"),
                    meta()
                        .withName("htmx-config")
                        .withContent("{\"historyCacheSize\":0,\"allowEval\":false}"),
                    link().withRel("stylesheet").withHref("/pilot.css"),
                    script().withSrc("/webjars/htmx.org/2.0.4/dist/htmx.min.js").attr("defer"),
                    script().withSrc("/pilot.js").attr("defer"),
                    title(name + " · whenigetamo")),
                body(
                    header(
                        div(
                                a(
                                        img()
                                            .withSrc("/fmy-mark.png")
                                            .attr("width", "40")
                                            .attr("height", "32")
                                            .withAlt(""),
                                        text("whenigetamo"))
                                    .withHref("/")
                                    .withClass("brand"),
                                a("Pilot feedback").withHref("/review"))
                            .withClass("frame split")),
                    main(section(content).withClass("sheet")).withClass("frame")))
            .attr("lang", "en")
            .render();
  }

  public static ATag back() {
    return a("← Task list").withHref("/").withClass("back");
  }

  public static InputTag hidden(String name, Object value) {
    return input().withType("hidden").withName(name).withValue(value.toString());
  }

  public static FormTag post(String url, CsrfToken token) {
    return form(
            div().attr("role", "alert"),
            hidden(token.getParameterName(), token.getToken()),
            hidden("key", UUID.randomUUID()))
        .withMethod("post")
        .withAction(url)
        .attr(dev.rebelcraft.j2html.htmx.HtmxAttributes.hxPost(url));
  }

  public static LabelTag privacy(String name, String labelText) {
    return label(
        input().withType("checkbox").withName(name).withValue("true"), text(" " + labelText));
  }

  public static View redirect(HtmxRequest request, String url) {
    return request.isHtmxRequest() ? new HtmxRedirectView(url) : new RedirectView(url);
  }

  @GetMapping("/login")
  String taskList() {
    return "redirect:/";
  }
}
