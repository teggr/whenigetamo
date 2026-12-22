package life.fmy.tasks;

import static dev.rebelcraft.j2html.htmx.HtmxAttributes.*;
import static j2html.TagCreator.*;
import static life.fmy.platform.web.PilotPage.*;

import j2html.tags.DomContent;
import java.util.*;
import org.springframework.security.web.csrf.CsrfToken;

final class TaskDetailView {
  private final Map<String, Object> task, proposal, search;
  private final List<Map<String, Object>> items;
  private final TaskForms forms;
  private final boolean ai;

  @SuppressWarnings("unchecked")
  TaskDetailView(
      Map<String, Object> task, Map<String, Tasks.Action> actions, CsrfToken csrf, boolean ai) {
    this.task = task;
    this.ai = ai;
    proposal = (Map<String, Object>) task.get("suggestion");
    search = (Map<String, Object>) task.get("stepSearch");
    items = rows(task, "items");
    forms = new TaskForms("/tasks/" + task.get("id"), revision(), csrf, actions);
  }

  int revision() {
    return ((Number) task.get("revision")).intValue();
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> rows(Map<String, Object> data, String key) {
    return (List<Map<String, Object>>) data.get(key);
  }

  private static String value(Map<String, Object> data, String key) {
    return Objects.toString(data.get(key), "");
  }

  String detail(String tab) {
    String original = value(task, "original");
    var goal =
        div(div(small("GOAL").withClass("label"), div(value(task, "goal")))).withClass("split");
    if (forms.actions().containsKey("goal")) goal.with(forms.editor("goal", value(task, "goal")));
    var tabs = nav().withClass("tabs");
    for (String name : List.of("Overview", "Attachments", "History")) {
      String id = name.toLowerCase(Locale.ROOT);
      var link = a(name).withHref(forms.path() + "?tab=" + id);
      if (id.equals(tab)) link.attr("aria-current", "page");
      tabs.with(link);
    }
    return page(
        original,
        back(),
        small(value(task, "state").toUpperCase(Locale.ROOT) + " TASK").withClass("label"),
        h1(original),
        goal,
        tabs,
        switch (tab) {
          case "attachments" -> attachments();
          case "history" -> history();
          default -> overview();
        });
  }

  private DomContent attachments() {
    var content = div();
    var evidence = rows(task, "evidence");
    if (evidence.isEmpty()) content.with(p("No attachments yet.").withClass("empty"));
    for (var e : evidence)
      content.with(
          article(("1".equals(value(e, "private")) ? "Private · " : "") + value(e, "label")));
    if (forms.actions().containsKey("note")) content.with(forms.editor("note", ""));
    return content.with(p(a("Documents and excerpts").withHref("/documents/" + task.get("id"))));
  }

  private DomContent history() {
    var content = div();
    for (var h : rows(task, "history"))
      content.with(article(small(value(h, "at")), div(value(h, "event"))));
    for (var r : rows(task, "reviews"))
      content.with(
          article(
              "Suggestion · "
                  + value(r, "status")
                  + " · "
                  + value(r, "action")
                  + " "
                  + value(r, "correction")
                  + " "
                  + value(r, "feedback")));
    return content;
  }

  private DomContent overview() {
    var content = div();
    boolean open = forms.actions().containsKey("goal");
    if (open) {
      for (var i : items) {
        if (value(i, "owner").isEmpty() || !"0".equals(value(i, "done"))) continue;
        var wait =
            div(strong("Waiting on " + i.get("owner")), div(value(i, "text"))).withClass("wait");
        if (i.get("day") != null) wait.with(small("Follow-up · " + i.get("day")));
        content.with(wait.with(forms.submit("finish-" + i.get("id"), "Reply received", false)));
      }
      content.with(decision());
    }
    if (task.get("deadline") != null)
      content.with(p("External deadline · " + task.get("deadline")));
    content.with(h2("Steps"));
    if (items.isEmpty()) content.with(p("No steps yet.").withClass("empty"));
    for (var i : items) {
      String id = value(i, "id"), answer = value(i, "recorded_answer");
      boolean done = "1".equals(value(i, "done")), mine = value(i, "owner").isEmpty();
      var description =
          div(
              div(value(i, "text")),
              small(!answer.isBlank() ? "Answered: " + answer : done ? "Done" : "Open"));
      if (i.get("day") != null)
        description.with(small((mine ? "Suggested · " : "Follow-up · ") + i.get("day")));
      var row = article(description).withClass("split");
      if (open && !done) {
        if (forms.actions().containsKey("answer-" + id)) row.with(forms.editor("answer-" + id, ""));
        else
          row.with(
              forms.submit("finish-" + id, mine ? "Complete action" : "Reply received", false));
      }
      content.with(row);
    }
    if (open) {
      var edits = div().withClass("actions");
      for (String cmd : List.of("action", "handoff", "decision", "deadline", "note"))
        edits.with(forms.editor(cmd, cmd.equals("deadline") ? value(task, "deadline") : ""));
      content.with(
          details(summary("Update task"), edits),
          details(
              summary("Close this task"),
              div(
                      forms.submit("achieved", "Mark goal achieved", true),
                      forms.submit("dropped", "Drop goal", false))
                  .withClass("actions")));
    }
    return content.with(
        forms.editor("delete", value(task, "original")),
        p(a("Refresh task").withHref(forms.path())));
  }

  DomContent decision() {
    var prompt =
        div(div().attr("role", "alert"), small("NEXT DECISION").withClass("label"))
            .withClass("prompt")
            .attr("aria-live", "polite");
    boolean ready = "ready".equals(proposal.get("status"));
    boolean waiting = "waiting".equals(search.get("status"));
    boolean pending = ai && "queued".equals(proposal.get("status"));
    if (waiting || pending)
      prompt
          .attr(hxGet(forms.path() + "/decision?rev=" + revision()))
          .attr(hxTrigger("every 3s"))
          .attr(hxSwap("outerHTML"));
    var next =
        items.stream()
            .filter(i -> value(i, "owner").isEmpty() && "0".equals(value(i, "done")))
            .min(Comparator.comparing(i -> !Objects.equals(i.get("id"), task.get("next_item"))))
            .orElse(null);
    String question =
        ready
            ? value(proposal, "action")
            : next == null ? "What needs to happen next?" : value(next, "text");
    prompt.with(h2(question), research());
    if (waiting || "review".equals(search.get("status"))) return prompt;
    if (ready) {
      prompt.with(p(value(proposal, "reason")));
      var answers = (List<?>) proposal.get("answers");
      if (!answers.isEmpty())
        prompt.with(
            p(
                "Suggested answers · "
                    + String.join(" · ", answers.stream().map(Object::toString).toList())));
      prompt.with(
          div(
                  forms.editor("accept", ""),
                  forms.editor("edit", question),
                  forms.editor("dismiss", ""))
              .withClass("actions"));
    } else if (next == null) prompt.with(forms.editor("action", ""));
    else {
      String answer = "answer-" + next.get("id");
      if (forms.actions().containsKey(answer)) {
        var choices = rows(next, "answerChoices");
        var options = div().withClass("actions");
        for (var choice : choices) options.with(forms.answer(answer, choice));
        prompt.with(
            options.with(
                forms.editor(answer, choices.isEmpty() ? "Answer question" : "Other…", "")),
            forms.help(answer));
      } else
        prompt.with(
            div(
                    forms.submit("finish-" + next.get("id"), "Complete action", true),
                    forms.editor("decision", ""))
                .withClass("actions"));
    }
    if (pending) prompt.with(small("Suggestion pending"));
    if (forms.actions().containsKey("retry"))
      prompt.with(p("Suggestion unavailable."), forms.submit("retry", "Retry suggestion", false));
    return prompt;
  }

  private DomContent research() {
    var block = div();
    switch (value(search, "status")) {
      case "waiting" ->
          block.with(
              strong("Waiting for the assistant"),
              p(value(search, "query")),
              forms.submit("cancel-research", "Cancel search", false));
      case "review" -> {
        block.with(strong("Ready for your review"));
        for (var result : rows(search, "options")) {
          String name = value(result, "name");
          block.with(
              article(
                  b(name),
                  p(value(result, "summary")),
                  a("Source for " + name)
                      .withHref(value(result, "source"))
                      .attr("rel", "noreferrer")
                      .attr("target", "_blank"),
                  forms.submit("pick-result-" + result.get("slot"), "Choose " + name, false)));
        }
        block.with(forms.submit("cancel-research", "Discard results", false));
      }
      case "failed" -> block.with(p("Search failed. Edit the question and try again."));
      case "empty" -> block.with(p("No sourced results. Refine the search question."));
    }
    for (String cmd : forms.actions().keySet())
      if (cmd.startsWith("research-")) block.with(forms.editor(cmd, value(task, "researchQuery")));
    return block;
  }
}
