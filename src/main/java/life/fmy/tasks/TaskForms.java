package life.fmy.tasks;

import static j2html.TagCreator.*;
import static life.fmy.platform.web.PilotPage.*;

import j2html.tags.DomContent;
import j2html.tags.specialized.FormTag;
import java.util.*;
import org.springframework.security.web.csrf.CsrfToken;

record TaskForms(String path, int revision, CsrfToken csrf, Map<String, Tasks.Action> actions) {
  FormTag formFor(String command) {
    return post(path + "/" + command, csrf).with(hidden("rev", revision));
  }

  DomContent submit(String command, String label, boolean primary) {
    return formFor(command)
        .withClass("inline")
        .with(button(label).withClass(primary ? "primary" : "secondary"));
  }

  DomContent editor(String command, String value) {
    return editor(command, actions.get(command).title(), value);
  }

  DomContent editor(String command, String title, String value) {
    var form = formFor(command);
    for (String field : actions.get(command).fields()) {
      switch (field) {
        case "private" -> form.with(privacy("private", "Keep private from AI"));
        case "owner" ->
            form.with(label(text("Who are you waiting on?"), input().withName(field).isRequired()));
        case "day" ->
            form.with(
                label(
                    text(
                        switch (command) {
                          case "handoff" -> "Follow-up date (optional)";
                          case "deadline" -> "External deadline (leave blank to clear)";
                          default -> "Suggested date (optional)";
                        }),
                    input().withName(field).withType("date").withValue(value)));
        case "feedback" ->
            form.with(label(text("What did it miss? (optional)"), input().withName(field)));
        case "query" ->
            form.with(
                p("Only include public information in the search question."),
                label(
                    text("Search question"),
                    textarea(value).withName(field).attr("maxlength", "500").isRequired()));
        case "text" ->
            form.with(
                label(
                    text(
                        switch (command) {
                          case "note" -> "Note";
                          case "goal" -> "Goal";
                          case "decision" -> "What did you decide?";
                          case "handoff" -> "What are you waiting for?";
                          case "action", "edit" -> "Next action";
                          default -> "Your answer";
                        }),
                    textarea(value)
                        .withName(field)
                        .attr("maxlength", "32000")
                        .attr("rows", "3")
                        .isRequired()));
      }
    }
    if (command.equals("delete"))
      form.with(
          p(
              "Delete “"
                  + value
                  + "”? This removes its steps, attachments and history from the live app. Backups"
                  + " keep their snapshots."));
    String save =
        command.startsWith("research-")
            ? "Start search"
            : command.startsWith("answer-")
                ? "Save answer"
                : switch (command) {
                  case "goal" -> "Save goal";
                  case "deadline" -> "Save deadline";
                  case "edit" -> "Use edited suggestion";
                  default -> actions.get(command).title();
                };
    form.with(div(button(save), a("Cancel").withHref(path)).withClass("actions"));
    return details(
            summary(title).withClass(command.equals("accept") ? "primary" : "secondary"), form)
        .withClass("editor");
  }

  DomContent answer(String command, Map<String, Object> choice) {
    String label = choice.get("label").toString();
    var form = formFor(command).withClass("inline");
    if (Boolean.TRUE.equals(choice.get("needsStartCheck"))) {
      return details(
              summary(label).withClass("secondary"),
              p("Do you need help taking this step?"),
              form.with(
                  button("Help me get started")
                      .withName("text")
                      .withValue(label + " — I need help getting started."),
                  button("I can take it from here")
                      .withClass("secondary")
                      .withName("text")
                      .withValue(label + " — I plan to take this step myself.")))
          .withClass("editor");
    }
    return form.with(hidden("text", label), button(label).withClass("secondary"));
  }

  DomContent help(String command) {
    return details(
        summary("I need help first…"),
        formFor(command)
            .with(
                hidden("help", "true"),
                label(
                    text("What do you need help with first?"),
                    textarea().withName("text").isRequired()),
                privacy("private", "Keep private from AI"),
                button("Save answer")));
  }
}
