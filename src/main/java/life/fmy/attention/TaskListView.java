package life.fmy.attention;

import static dev.rebelcraft.j2html.htmx.HtmxAttributes.*;
import static j2html.TagCreator.*;
import static life.fmy.platform.web.PilotPage.hidden;

import j2html.tags.DomContent;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import life.fmy.attention.AttentionPolicy.*;
import org.springframework.web.util.UriComponentsBuilder;

record TaskListView(AttentionQuery.Feed feed, String q, LocalDate day, int month) {
  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK);

  DomContent list() {
    var search =
        form(
                div().attr("role", "alert"),
                input()
                    .withType("search")
                    .withName("q")
                    .withValue(q)
                    .attr("aria-label", "Search tasks")
                    .withPlaceholder("Search tasks"),
                hidden("month", month),
                button("Search").withClass("secondary"))
            .withMethod("get")
            .withAction("/")
            .withClass("search")
            .attr(hxGet("/matches"))
            .attr(hxTarget("#results"))
            .attr(hxSwap("outerHTML"))
            .attr(hxTrigger("input changed delay:250ms, submit"))
            .attr(hxSync("this:replace"));
    if (day != null) search.with(hidden("day", day));
    return div(
        div(search, a("Add task").withHref("/tasks/new").withClass("primary")).withClass("toolbar"),
        results());
  }

  private String url(int offset, LocalDate filter) {
    var uri = UriComponentsBuilder.fromPath("/").queryParam("month", offset);
    if (filter != null) uri.queryParam("day", filter);
    return uri.queryParam("q", "{q}").encode().buildAndExpand(q).toUriString();
  }

  DomContent results() {
    var first = YearMonth.from(feed.today()).plusMonths(month);
    var panel = div().withId("results");
    var heading =
        div(
                a("‹").withHref(url(month - 1, day)).attr("aria-label", "Previous month"),
                span(
                        span("Suggested").withClass("suggested"),
                        span("Follow-up").withClass("follow"))
                    .withClass("legend"),
                a("›").withHref(url(month + 1, day)).attr("aria-label", "Next month"))
            .withClass("split calendar-nav");
    panel.with(
        div().attr("role", "alert"),
        heading,
        div(calendar(first), calendar(first.plusMonths(1))).withClass("months"),
        div(
                h2(day == null ? "All tasks" : DATE.format(day)),
                day == null ? text("") : a("Show all tasks").withHref(url(month, null)))
            .withClass("split"));
    var rows = div().attr("aria-live", "polite");
    int count = 0;
    boolean pending = false;
    for (var task : feed.tasks()) {
      pending |=
          Boolean.TRUE.equals(task.get("suggestionPending"))
              || "waiting".equals(task.get("researchState"));
      if (day != null && !((Collection<?>) task.get("dates")).contains(day.toString())) continue;
      String words =
          task.get("original")
              + " "
              + task.get("goal")
              + " "
              + task.get("next")
              + " "
              + task.get("handoffs");
      if (!words.toLowerCase(Locale.UK).contains(q.strip().toLowerCase(Locale.UK))) continue;
      rows.with(row(task));
      count++;
    }
    if (count == 0) rows.with(p("No tasks match.").withClass("empty"));
    if (pending)
      panel
          .attr(hxGet("/matches"))
          .attr("hx-include", ".search")
          .attr(hxTrigger("every 4s"))
          .attr(hxSwap("outerHTML"))
          .attr(hxSync(".search:drop"));
    return panel.with(rows);
  }

  private DomContent calendar(YearMonth m) {
    var grid = div().withClass("days");
    for (String d : List.of("M", "T", "W", "T", "F", "S", "S")) grid.with(small(d));
    for (int i = 1; i < m.atDay(1).getDayOfWeek().getValue(); i++) grid.with(span());
    for (int n = 1; n <= m.lengthOfMonth(); n++) {
      var date = m.atDay(n);
      int suggested = 0, follow = 0;
      for (var t : feed.tasks()) {
        if (!"open".equals(t.get("state"))
            || !((Collection<?>) t.get("dates")).contains(date.toString())) continue;
        if (timings(t).contains(new Timing(Kind.FOLLOW_UP, date))) follow++;
        else suggested++;
      }
      var link =
          a(span("" + n))
              .withHref(url(month, date))
              .attr(
                  "aria-label",
                  DATE.format(date) + ", " + suggested + " suggested, " + follow + " follow-ups");
      if (date.equals(feed.today())) link.attr("aria-current", "date");
      if (date.equals(day)) link.withClass("selected");
      if (suggested > 0) link.with(small("" + suggested).withClass("suggested"));
      if (follow > 0) link.with(small("" + follow).withClass("follow"));
      grid.with(link);
    }
    return div(h2(m.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.UK))), grid);
  }

  @SuppressWarnings("unchecked")
  private List<Timing> timings(Map<String, Object> task) {
    return (List<Timing>) task.get("timing");
  }

  private DomContent row(Map<String, Object> t) {
    var copy = div(strong(t.get("original").toString()), div(t.get("next").toString()));
    for (var wait : (List<?>) t.get("handoffs")) copy.with(small("Waiting on " + wait));
    var timing = div().withClass("timing");
    for (var entry : timings(t)) {
      String type =
          entry.kind() == Kind.FOLLOW_UP && feed.today().equals(entry.day())
              ? "Follow up today"
              : entry.kind().label;
      timing.with(small(type + " · " + DATE.format(entry.day())));
    }
    return a(copy, timing, span("›").attr("aria-hidden", "true"))
        .withHref("/tasks/" + t.get("id"))
        .withClass(Integer.valueOf(0).equals(t.get("rank")) ? "task due" : "task");
  }
}
