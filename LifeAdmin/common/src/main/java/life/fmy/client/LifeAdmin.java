package life.fmy.client;

import static com.codename1.ui.CN.*;
import static life.fmy.client.Paper.*;

import com.codename1.components.SpanLabel;
import com.codename1.io.*;
import com.codename1.processing.Result;
import com.codename1.system.Lifecycle;
import com.codename1.ui.*;
import com.codename1.ui.layouts.*;
import java.io.*;
import java.util.*;

public class LifeAdmin extends Lifecycle {
  private String origin, csrf, csrfHeader, tasksUrl, selectedDay = "", search = "";
  private int offset;
  private Map feed;

  private static Map map(Map m, String k) {
    return (Map) m.get(k);
  }

  private static String str(Map m, String k) {
    Object v = m.get(k);
    return v == null ? "" : v.toString();
  }

  private static String href(Map m, String rel) {
    return str(map(map(m, "_links"), rel), "href");
  }

  private static java.util.List<Map> rows(Map m, String k) {
    return (java.util.List<Map>) m.get(k);
  }

  public void runApp() {
    origin = getProperty("browser.window.location.origin", "http://127.0.0.1:8187");
    Form loading = screen();
    Container message = sheet(body(loading, null));
    pad(message, 20, 20, 16);
    message.add(wrap("Opening tasks…", 16, false, false, MUTED));
    loading.show();
    callSerially(this::startSession);
  }

  private void startSession() {
    Map root = request("/api", null, null, null);
    if (root == null) return;
    csrf = str(root, "csrfToken");
    csrfHeader = str(root, "csrfHeader");
    tasksUrl = href(root, "tasks");
    refresh();
  }

  private Map request(String path, Map body, String revision, String key) {
    ConnectionRequest r = new ConnectionRequest();
    r.setUrl(origin + path);
    r.setFailSilently(true);
    r.setTimeout(15000);
    r.addRequestHeader("Accept", "application/prs.hal-forms+json");
    if (body != null) {
      r.setPost(true);
      r.setHttpMethod("POST");
      r.setContentType("application/json");
      r.setRequestBody(Result.fromContent(body).toString());
      r.addRequestHeader(csrfHeader, csrf);
      r.addRequestHeader("Idempotency-Key", key);
      if (revision != null) r.addRequestHeader("If-Match", revision);
    } else r.setPost(false);
    NetworkManager.getInstance().addToQueueAndWait(r);
    int code = r.getResponseCode();
    if (code == 403 && body != null) {
      Map root = request("/api", null, null, null);
      if (root != null) {
        csrf = str(root, "csrfToken");
        csrfHeader = str(root, "csrfHeader");
        Dialog.show(
            "Please try again", "The connection was refreshed. Try saving again.", "OK", null);
      }
      return null;
    }
    if (code == 409) {
      Dialog.show(
          "Task updated",
          "Another edit was saved. Open the task again to see the latest version.",
          "Refresh",
          null);
      refresh();
      return null;
    }
    if (code >= 200 && code < 300)
      try {
        return JSONParser.parseJSON(new String(r.getResponseData(), "UTF-8"));
      } catch (Exception ignored) {
      }
    Dialog.show(
        "Could not load or save",
        "Check your connection and the values you entered. Response " + code + ".",
        "OK",
        null);
    return null;
  }

  private void refresh() {
    Map data = request(tasksUrl, null, null, null);
    if (data != null) {
      feed = data;
      home();
    }
  }

  private void open(String link) {
    Map t = request(link, null, null, null);
    if (t != null) detail(t);
  }

  private final String[] months = {
    "January",
    "February",
    "March",
    "April",
    "May",
    "June",
    "July",
    "August",
    "September",
    "October",
    "November",
    "December"
  };
  private String tab = "Overview";

  private static String dayLabel(String iso) {
    if (iso.length() < 10) return iso;
    String[] names = {
      "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    };
    return Integer.parseInt(iso.substring(8, 10))
        + " "
        + names[Integer.parseInt(iso.substring(5, 7)) - 1];
  }

  private void home() {
    Form f = screen();
    TextField query = new TextField(search, "Find a task…");
    field(query);
    query.setAccessibilityText("Find a task");
    query.setPreferredW(px(260));
    Button capture = control("+ Add task", true, () -> editor(feed, "capture", null));
    query.getAllStyles().setMarginRight(px(6));
    Container tools = compact() ? split(query, capture) : bar(query, capture);
    Container body = body(f, tools), paper = sheet(body);
    Container calendar = col();
    pad(calendar, 12, 12, compact() ? 8 : 18);
    Container legend = spaced(key("Suggested", 0xd9ecdf), key("Due", 0xf5deb6));
    Container nav =
        spaced(
            mini(
                "‹",
                () -> {
                  offset--;
                  home();
                }),
            mini(
                "Today",
                () -> {
                  offset = 0;
                  selectedDay = "";
                  home();
                }),
            mini(
                "›",
                () -> {
                  offset++;
                  home();
                }));
    nav.getComponentAt(0).setAccessibilityText("Previous month");
    nav.getComponentAt(2).setAccessibilityText("Next month");
    calendar.add(split(legend, nav));
    String today = str(feed, "today");
    Container pair = new Container(new GridLayout(1, 2));
    reset(pair);
    Container one = month(today, offset), two = month(today, offset + 1);
    one.getAllStyles().setMarginRight(px(compact() ? 4 : 10));
    two.getAllStyles().setMarginLeft(px(compact() ? 4 : 10));
    pair.add(one);
    pair.add(two);
    calendar.add(pair);
    paper.add(calendar);
    paper.add(line());
    Container heading =
        split(
            bar(
                label(
                    selectedDay.isEmpty() ? "All tasks" : dayLabel(selectedDay),
                    21,
                    false,
                    true,
                    INK)),
            selectedDay.isEmpty()
                ? bar()
                : mini(
                    "Show all tasks",
                    () -> {
                      selectedDay = "";
                      home();
                    }));
    pad(heading, 11, 11, 20);
    paper.add(heading);
    Container list = col();
    paper.add(list);
    Runnable filter =
        () -> {
          search = query.getText();
          list.removeAll();
          for (Map row : rows(map(feed, "_embedded"), "tasks")) {
            if (!selectedDay.isEmpty()
                && !((java.util.List) row.get("dates")).contains(selectedDay)) continue;
            String words =
                str(row, "goal")
                    + " "
                    + str(row, "original")
                    + " "
                    + str(row, "next")
                    + " "
                    + str(row, "handoffs");
            if (words.toLowerCase().contains(search.toLowerCase())) {
              list.add(line());
              list.add(taskRow(row));
            }
          }
          if (list.getComponentCount() == 0) {
            Label empty = label("No tasks match.", 15, false, false, MUTED);
            pad(empty, 14, 16, 20);
            list.add(empty);
          }
          list.revalidate();
        };
    query.addDataChangedListener((type, pos) -> filter.run());
    query.addActionListener(e -> filter.run());
    filter.run();
    Button feedback =
        plain("Pilot feedback", 13, false, () -> execute(origin + href(feed, "review")));
    Button refresh = plain("Refresh", 13, false, this::refresh);
    Container foot = spaced(feedback, refresh);
    pad(foot, 16, 0, 0);
    body.add(foot);
    adapt(f, this::home);
    f.show();
    if (!pendingUpdates(feed).isEmpty()) {
      pollUpdates(
          f,
          () -> {
            Map latest = request(tasksUrl, null, null, null);
            if (latest == null || Display.getInstance().getCurrent() != f) return true;
            if (pendingUpdates(feed).equals(pendingUpdates(latest))) return false;
            feed = latest;
            home();
            return true;
          });
    }
  }

  private static java.util.List<String> pendingUpdates(Map list) {
    java.util.List<String> ids = new ArrayList<>();
    for (Map row : rows(map(list, "_embedded"), "tasks")) {
      if ("waiting".equals(str(row, "researchState"))) ids.add("research-" + str(row, "id"));
      if ("true".equalsIgnoreCase(str(row, "suggestionPending"))) ids.add("suggestion-" + str(row, "id"));
    }
    return ids;
  }

  private static boolean suggestionPending(Map task) {
    return "true".equalsIgnoreCase(str(task, "aiEnabled"))
        && "open".equals(str(task, "state"))
        && "queued".equals(str(map(task, "suggestion"), "status"));
  }

  private interface PendingRefresh {
    boolean finished();
  }

  private static void pollUpdates(Form form, PendingRefresh refresh) {
    new com.codename1.ui.util.UITimer(
            () -> {
              if (Display.getInstance().getCurrent() == form
                  && !refresh.finished()
                  && Display.getInstance().getCurrent() == form) pollUpdates(form, refresh);
            })
        .schedule(3500, false, form);
  }

  private static void adapt(Form form, Runnable redraw) {
    boolean narrow = compact();
    form.addSizeChangedListener(
        e -> {
          if (narrow != compact())
            callSerially(
                () -> {
                  if (Display.getInstance().getCurrent() == form) redraw.run();
                });
        });
  }

  private static Button plain(String title, int size, boolean bold, Runnable cb) {
    Button b = new Button(title);
    reset(b);
    b.getAllStyles().setFgColor(GREEN);
    b.getAllStyles().setFont(font(size, bold, false));
    b.addActionListener(e -> cb.run());
    return b;
  }

  private static Button mini(String title, Runnable cb) {
    Button b = control(title, false, cb);
    b.getAllStyles().setFont(font(13, false, false));
    pad(b, 6, 6, 8);
    return b;
  }

  private static Component key(String name, int color) {
    Label chip = label("", 10, false, false, GREEN);
    surface(chip, color, color, 4);
    chip.setPreferredW(px(14));
    chip.setPreferredH(px(10));
    chip.getAllStyles().setMarginRight(px(4));
    return bar(chip, label(name, compact() ? 11 : 13, false, false, MUTED));
  }

  private Container taskRow(Map row) {
    boolean due = ((Number) row.get("rank")).intValue() == 0;
    Container left = col();
    left.add(wrap(str(row, "original"), 19, true, false, GREEN));
    Component next = wrap(str(row, "next"), 16, false, false, INK);
    next.getAllStyles().setMarginTop(px(4));
    left.add(next);
    for (Object w : (java.util.List) row.get("handoffs")) {
      Component wait = wrap("Waiting on " + w, 13, false, false, MUTED);
      wait.getAllStyles().setMarginTop(px(5));
      left.add(wait);
    }
    Container timing = col();
    for (Object d : (java.util.List) row.get("dateLabels")) {
      String text = d.toString();
      int pos = text.lastIndexOf(" · ");
      if (pos >= 0) {
        String date = text.substring(pos + 3);
        String type = text.substring(0, pos);
        if (type.equals("Follow-up") && date.equals(str(feed, "today"))) type = "Follow up today";
        text = type + " · " + dayLabel(date);
      }
      timing.add(label(text, 13, true, false, due ? 0x875315 : 0x43624b));
    }
    Button arrow =
        plain(
            "›",
            24,
            false,
            () -> {
              tab = "Overview";
              open(href(row, "self"));
            });
    arrow.setAccessibilityText("Open " + str(row, "original"));
    arrow.getAllStyles().setMarginLeft(px(14));
    Container content;
    if (compact()) {
      left.add(timing);
      timing.getAllStyles().setMarginTop(px(8));
      content = split(left, bar(arrow));
    } else content = split(left, bar(timing, arrow));
    content.setLeadComponent(arrow);
    pad(content, 20, 20, 22);
    if (due) {
      fill(content, 0xfff6df);
      Container stripe = col();
      fill(stripe, 0xa06624);
      stripe.setPreferredW(px(4));
      Container outer = BorderLayout.centerEastWest(content, null, stripe);
      reset(outer);
      return outer;
    }
    return content;
  }

  private Container month(String today, int delta) {
    java.util.Calendar c = java.util.Calendar.getInstance();
    int y = Integer.parseInt(today.substring(0, 4)),
        m = Integer.parseInt(today.substring(5, 7)) - 1 + delta;
    while (m < 0) {
      m += 12;
      y--;
    }
    while (m > 11) {
      m -= 12;
      y++;
    }
    c.set(java.util.Calendar.DATE, 1);
    c.set(java.util.Calendar.YEAR, y);
    c.set(java.util.Calendar.MONTH, m);
    String prefix = y + "-" + two(m + 1) + "-";
    Container box = col();
    Label title = label(months[m] + " " + y, compact() ? 17 : 21, false, true, INK);
    pad(title, 6, 6, 0);
    box.add(title);
    Container grid = new Container(new GridLayout(1, 7));
    reset(grid);
    for (String d : new String[] {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"}) {
      Label wd = label(compact() ? d.substring(0, 1) : d, 10, false, false, MUTED);
      wd.getAllStyles().setAlignment(Component.CENTER);
      grid.add(wd);
    }
    box.add(grid);
    grid = new Container(new GridLayout(1, 7));
    reset(grid);
    int pad = (c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7;
    for (int i = 0; i < pad; i++) grid.add(col());
    int count =
        new int[] {
              31,
              (y % 4 == 0 && (y % 100 != 0 || y % 400 == 0)) ? 29 : 28,
              31,
              30,
              31,
              30,
              31,
              31,
              30,
              31,
              30,
              31
            }
            [m];
    for (int n = 1; n <= count; n++) {
      String day = prefix + two(n);
      int suggested = 0, due = 0;
      for (Map r : rows(map(feed, "_embedded"), "tasks")) {
        if (!"open".equals(str(r, "state")) || !((java.util.List) r.get("dates")).contains(day))
          continue;
        boolean follow = false;
        for (Object d : (java.util.List) r.get("dateLabels"))
          if (d.toString().endsWith(day) && !d.toString().startsWith("Suggested")) follow = true;
        if (follow) due++;
        else suggested++;
      }
      Button b =
          plain(
              "" + n,
              13,
              day.equals(today),
              () -> {
                selectedDay = day;
                home();
              });
      b.getAllStyles().setAlignment(Component.CENTER);
      if (day.equals(today)) {
        surface(b, GREEN, GREEN, 11);
        b.getAllStyles().setFgColor(0xffffff);
      }
      b.setPreferredW(px(21));
      b.setPreferredH(px(21));
      b.setAccessibilityText(day + ", " + suggested + " suggested, " + due + " due");
      Container marks = FlowLayout.encloseCenterMiddle();
      reset(marks);
      if (suggested > 0) marks.add(calendarMark(suggested, 0xd9ecdf));
      if (due > 0) marks.add(calendarMark(due, 0xf5deb6));
      Container cell;
      if (compact()) {
        cell = col();
        cell.add(FlowLayout.encloseCenter(b));
        cell.add(marks);
      } else {
        cell = FlowLayout.encloseCenterMiddle(b, marks);
        reset(cell);
      }
      cell.setLeadComponent(b);
      cell.setPreferredH(px(compact() ? 32 : 28));
      if (day.equals(selectedDay)) surface(cell, 0xe8efe4, GREEN, 4);
      grid.add(cell);
    }
    box.add(grid);
    return box;
  }

  private static Label calendarMark(int count, int color) {
    Label l = label(compact() ? "" : Integer.toString(count), 10, true, false, GREEN);
    if (compact()) {
      l.setPreferredW(px(7));
      l.setPreferredH(px(4));
      l.getAllStyles().setMarginRight(px(1));
    }
    surface(l, color, color, 3);
    pad(l, 1, 1, 2);
    return l;
  }

  private static String two(int n) {
    return n < 10 ? "0" + n : "" + n;
  }

  private void detail(Map task) {
    Form f = screen();
    Container body = body(f, null), paper = sheet(body);
    int side = compact() ? 16 : 32;
    Map forms = map(task, "_templates");
    Container intro = col();
    pad(intro, 25, 23, side);
    intro.add(bar(control("← Task list", false, this::refresh)));
    Label state = overline(str(task, "state").toUpperCase() + " TASK");
    pad(state, 15, 7, 0);
    intro.add(state);
    intro.add(wrap(str(task, "original"), compact() ? 32 : 43, false, true, INK));
    Container goal = col();
    Label goalLabel = overline("GOAL");
    pad(goalLabel, 0, 5, 0);
    goal.add(goalLabel);
    goal.add(wrap(str(task, "goal"), 15, false, false, INK));
    Container goalBar =
        split(
            goal,
            forms.containsKey("goal") ? bar(action(task, "goal", "Edit goal", false)) : bar());
    pad(goalBar, 28, 4, 0);
    intro.add(goalBar);
    paper.add(intro);
    Container tabs = bar();
    pad(tabs, 12, 0, side);
    for (String name : new String[] {"Overview", "Attachments", "History"}) {
      Button b =
          plain(
              name,
              14,
              name.equals(tab),
              () -> {
                tab = name;
                detail(task);
              });
      pad(b, 9, 11, 0);
      b.getAllStyles().setMarginRight(px(16));
      if (name.equals(tab))
        b.getAllStyles()
            .setBorder(com.codename1.ui.plaf.Border.createUnderlineBorder(px(3), GREEN));
      tabs.add(b);
    }
    paper.add(tabs);
    paper.add(line());
    Container section = col();
    pad(section, 24, 27, side);
    paper.add(section);
    if (tab.equals("History")) {
      for (Map h : rows(task, "history")) {
        section.add(label(str(h, "at"), 13, false, false, MUTED));
        section.add(wrap(str(h, "event"), 16, false, false, INK));
        section.add(line());
      }
      for (Map r : rows(task, "reviews"))
        section.add(
            wrap(
                "Suggestion · "
                    + str(r, "status")
                    + " · "
                    + str(r, "action")
                    + " "
                    + str(r, "correction")
                    + " "
                    + str(r, "feedback"),
                15,
                false,
                false,
                MUTED));
    } else if (tab.equals("Attachments")) {
      if (rows(task, "evidence").isEmpty())
        section.add(wrap("No attachments yet.", 15, false, false, MUTED));
      for (Map e : rows(task, "evidence")) {
        section.add(
            wrap(
                (((Number) e.get("private")).intValue() == 1 ? "Private · " : "") + str(e, "label"),
                15,
                false,
                false,
                INK));
        section.add(line());
      }
      if (forms.containsKey("note")) section.add(bar(action(task, "note", "Add a note", false)));
      section.add(
          bar(
              control(
                  "Documents and excerpts",
                  false,
                  () -> execute(origin + href(task, "documents")))));
    } else overview(task, section);
    Container footer = bar(plain("Refresh task", 13, false, () -> open(href(task, "self"))));
    pad(footer, 16, 8, 0);
    body.add(footer);
    adapt(f, () -> detail(task));
    f.show();
    boolean waiting = "waiting".equals(str(map(task, "stepSearch"), "status"));
    boolean pending = suggestionPending(task);
    if (waiting || pending) {
      pollUpdates(
          f,
          () -> {
            Map fresh = request(href(task, "self"), null, null, null);
            if (fresh == null) return true;
            if (waiting == "waiting".equals(str(map(fresh, "stepSearch"), "status"))
                && pending == suggestionPending(fresh)
                && str(task, "revision").equals(str(fresh, "revision"))) return false;
            if (Display.getInstance().getCurrent() == f) detail(fresh);
            return true;
          });
    }
  }

  private Button action(Map task, String cmd, String title, boolean primary) {
    return control(title, primary, () -> editor(task, cmd, task));
  }

  private void saveAnswer(Map task, String command, String answer, String key) {
    Map<String, String> values = new LinkedHashMap<>();
    values.put("text", answer);
    Map template = map(map(task, "_templates"), command);
    Map result =
        request(
            str(template, "target"),
            values,
            String.valueOf(((Number) task.get("revision")).intValue()),
            key);
    if (result != null) detail(result);
  }

  private Button answerChoice(Map task, String command, String question, String answer) {
    String key = Util.getUUID();
    return control(
        answer,
        false,
        () -> {
          String q = question.trim().toLowerCase();
          String a = answer.trim().toLowerCase();
          boolean planning =
              q.startsWith("would you like")
                  || q.startsWith("do you want")
                  || q.startsWith("should we")
                  || q.startsWith("shall we");
          if (!planning || a.startsWith("no") || a.startsWith("wait") || a.contains("already")) {
            saveAnswer(task, command, answer, key);
            return;
          }
          Form f = screen();
          Container c = sheet(body(f, null));
          pad(c, 24, 24, compact() ? 16 : 32);
          c.add(bar(control("← Back", false, () -> detail(task))));
          Component heading = wrap("Do you need help taking this step?", 28, false, true, INK);
          pad(heading, 16, 12, 0);
          c.add(heading);
          c.add(wrap(question, 18, false, true, INK));
          Component selected = wrap("Your choice: " + answer, 16, true, false, INK);
          pad(selected, 10, 10, 0);
          c.add(selected);
          Component hint =
              wrap(
                  "This records your plan. You can confirm what happened afterwards.",
                  15,
                  false,
                  false,
                  MUTED);
          pad(hint, 0, 16, 0);
          c.add(hint);
          c.add(
              spaced(
                  control(
                      "Help me get started",
                      true,
                      () ->
                          saveAnswer(
                              task, command, answer + " — I need help getting started.", key)),
                  control(
                      "I can take it from here",
                      false,
                      () ->
                          saveAnswer(
                              task,
                              command,
                              answer + " — I plan to take this step myself.",
                              key))));
          f.show();
        });
  }

  private static boolean yesNoQuestion(String question) {
    String lower = question.trim().toLowerCase();
    String first = lower.substring(0, (lower + " ").indexOf(' '));
    return " am are is was were do does did can could will would shall should may might has have had "
                .indexOf(" " + first + " ")
            >= 0
        && lower.indexOf(" or ") < 0;
  }

  private Button researchCommand(Map task, String command, String label, boolean primary) {
    String key = Util.getUUID();
    return control(
        label,
        primary,
        () -> {
          Map result =
              request(
                  str(map(map(task, "_templates"), command), "target"),
                  new LinkedHashMap<>(),
                  String.valueOf(((Number) task.get("revision")).intValue()),
                  key);
          if (result != null) detail(result);
        });
  }

  private boolean researchSection(Map task, Container prompt) {
    Map job = map(task, "stepSearch");
    String state = str(job, "status");
    boolean waiting = state.equals("waiting"), review = state.equals("review");
    if (waiting || review) {
      prompt.add(overline(waiting ? "WAITING FOR THE ASSISTANT" : "READY FOR YOUR REVIEW"));
      prompt.add(wrap(str(job, "query"), 17, false, false, INK));
      if (review)
        for (Map option : rows(job, "options")) {
          prompt.add(line());
          Container entry = col();
          pad(entry, 12, 14, 0);
          prompt.add(entry);
          entry.add(wrap(str(option, "name"), 18, true, false, INK));
          Component description = wrap(str(option, "summary"), 15, false, false, INK);
          pad(description, 6, 8, 0);
          entry.add(description);
          Button source = plain("View source", 14, false, () -> execute(str(option, "source")));
          source.setAccessibilityText("View source for " + str(option, "name"));
          Button choose =
              researchCommand(
                  task,
                  "pick-result-" + ((Number) option.get("slot")).intValue(),
                  "Choose this result",
                  false);
          choose.setAccessibilityText("Choose " + str(option, "name"));
          entry.add(spaced(choose, source));
        }
      prompt.add(
          bar(
              researchCommand(
                  task, "cancel-research", waiting ? "Cancel search" : "Discard results", false)));
      return true;
    }
    if (state.equals("failed") || state.equals("empty") || state.equals("cancelled"))
      prompt.add(
          wrap(
              state.equals("failed")
                  ? "The search could not finish."
                  : state.equals("empty")
                      ? "No sourced results found. Try a more specific search."
                      : "Search cancelled.",
              15,
              false,
              false,
              MUTED));
    if (map(task, "_templates").containsKey("research"))
      prompt.add(
          bar(
              action(
                  task,
                  "research",
                  state.isEmpty() ? "Research this step" : "Search again",
                  false)));
    return false;
  }

  private void overview(Map task, Container section) {
    Map forms = map(task, "_templates"), p = map(task, "suggestion");
    Map next = null;
    for (Map i : rows(task, "items")) {
      if (((Number) i.get("done")).intValue() == 1) continue;
      String owner = str(i, "owner"), finish = "finish-" + ((Number) i.get("id")).longValue();
      if (owner.isEmpty()) {
        if (next == null || str(i, "id").equals(str(task, "next_item"))) next = i;
        continue;
      }
      Container wait = col();
      surface(wait, AMBER, AMBER, 8);
      pad(wait, 16, 16, 16);
      wait.add(wrap("Waiting on " + owner, 16, true, false, INK));
      Component what = wrap(str(i, "text"), 15, false, false, INK);
      pad(what, 12, 12, 0);
      wait.add(what);
      if (!str(i, "day").isEmpty())
        wait.add(label("Follow-up · " + dayLabel(str(i, "day")), 13, false, false, MUTED));
      if (forms.containsKey(finish)) wait.add(bar(action(task, finish, "Reply received", false)));
      section.add(wait);
      wait.getAllStyles().setMarginBottom(px(12));
    }
    if ("open".equals(str(task, "state"))) {
      Container prompt = col();
      surface(prompt, SAGE, 0xcfdcc5, 10);
      pad(prompt, 19, 19, 20);
      prompt.add(overline("NEXT DECISION"));
      boolean suggested = "ready".equals(str(p, "status"));
      String question =
          suggested
              ? str(p, "action")
              : next == null ? "What needs to happen next?" : str(next, "text");
      boolean completion =
          !suggested
              && next != null
              && !forms.containsKey("answer-" + ((Number) next.get("id")).longValue());
      Component q =
          wrap(completion ? "Is the current action complete?" : question, 25, false, true, INK);
      pad(q, 8, 12, 0);
      prompt.add(q);
      if (completion) {
        Component instruction = wrap(question, 15, false, false, INK);
        pad(instruction, 0, 14, 0);
        prompt.add(instruction);
      }
      boolean researching = researchSection(task, prompt);
      if (!researching) {
        if (suggested) {
          prompt.add(wrap(str(p, "reason"), 15, false, false, INK));
          java.util.List<String> answers = (java.util.List<String>) p.get("answers");
          if (answers != null && !answers.isEmpty()) {
            Component preview =
                wrap(
                    "Suggested answers: " + com.codename1.util.StringUtil.join(answers, " · "),
                    15,
                    false,
                    false,
                    INK);
            pad(preview, 8, 12, 0);
            prompt.add(preview);
          }
          Container choices = bar();
          for (String k : new String[] {"accept", "edit", "dismiss"})
            choices.add(action(task, k, str(map(forms, k), "title"), k.equals("accept")));
          prompt.add(choices);
        } else if (next != null) {
          String finish = "finish-" + ((Number) next.get("id")).longValue();
          String answer = "answer-" + ((Number) next.get("id")).longValue();
          if (forms.containsKey(answer)) {
            java.util.List<String> options = (java.util.List<String>) next.get("answers");
            if (options == null || options.isEmpty()) {
              options = new ArrayList<>();
              if (yesNoQuestion(question)) {
                options.add("Yes");
                options.add("No");
              }
            }
            if (options.isEmpty()) prompt.add(bar(action(task, answer, "Answer question", true)));
            else {
              Container choices = compact() ? col() : bar();
              for (String option : options) {
                Button choice = answerChoice(task, answer, question, option);
                choice.getAllStyles().setMarginRight(px(6));
                choice.getAllStyles().setMarginBottom(px(6));
                choices.add(choice);
              }
              choices.add(action(task, answer, "Other…", false));
              prompt.add(choices);
            }
            prompt.add(
                bar(control("I need help first…", false, () -> editor(task, answer, task, true))));
          } else {
            Button decide = action(task, "decision", "Record decision", !completion),
                finishStep = action(task, finish, "Complete action", completion);
            prompt.add(completion ? spaced(finishStep, decide) : spaced(decide, finishStep));
          }
        } else prompt.add(bar(action(task, "action", "Add an action", true)));
        if (suggestionPending(task))
          prompt.add(label("Suggestion pending", 13, false, false, MUTED));
        if (forms.containsKey("retry"))
          prompt.add(bar(action(task, "retry", "Retry suggestion", false)));
      }
      section.add(prompt);
    }
    if (!str(task, "deadline").isEmpty())
      section.add(
          label("External deadline · " + dayLabel(str(task, "deadline")), 14, true, false, GREEN));
    Label steps = label("Steps", 21, false, true, INK);
    pad(steps, 20, 10, 0);
    section.add(steps);
    for (Map i : rows(task, "items")) {
      String cmd = "finish-" + ((Number) i.get("id")).longValue();
      boolean done = ((Number) i.get("done")).intValue() == 1;
      String recorded = str(i, "recorded_answer");
      Component text =
          wrap(
              (done ? "✓  " : "○  ")
                  + str(i, "text")
                  + " · "
                  + (!recorded.isEmpty() ? "Answered: " + recorded : done ? "Done" : "Open"),
              15,
              false,
              false,
              INK);
      String answerCommand = "answer-" + ((Number) i.get("id")).longValue();
      boolean answerable = forms.containsKey(answerCommand);
      Container row =
          split(
              text,
              forms.containsKey(cmd)
                  ? bar(
                      mini(
                          answerable
                              ? "Answer question"
                              : str(i, "owner").isEmpty() ? "Complete action" : "Reply received",
                          () -> editor(task, answerable ? answerCommand : cmd, task)))
                  : bar());
      pad(row, 10, 10, 0);
      section.add(row);
    }
    Container edits = bar();
    for (String k : new String[] {"action", "handoff", "decision", "deadline", "note"})
      if (forms.containsKey(k)) edits.add(action(task, k, str(map(forms, k), "title"), false));
    if (edits.getComponentCount() > 0) section.add(disclosure("Update task", edits));
    if (forms.containsKey("achieved"))
      section.add(
          disclosure(
              "Close this task",
              spaced(
                  action(task, "achieved", "Mark achieved", false),
                  action(task, "dropped", "Drop task", false))));
    if (forms.containsKey("delete")) section.add(bar(action(task, "delete", "Delete task", false)));
  }

  private Container disclosure(String title, Container inner) {
    Container c = col();
    inner.setHidden(true);
    Button[] toggle = new Button[1];
    toggle[0] =
        plain(
            "▸  " + title,
            15,
            false,
            () -> {
              inner.setHidden(!inner.isHidden());
              toggle[0].setText((inner.isHidden() ? "▸  " : "▾  ") + title);
              c.getComponentForm().revalidate();
            });
    pad(toggle[0], 8, 8, 0);
    c.add(bar(toggle[0]));
    c.add(inner);
    return c;
  }

  private void editor(Map resource, String k, Map task) {
    editor(resource, k, task, false);
  }

  private void editor(Map resource, String k, Map task, boolean helpFirst) {
    Map template = map(map(resource, "_templates"), k);
    Form f = screen();
    Container edit = sheet(body(f, null));
    pad(edit, 24, 24, compact() ? 16 : 32);
    edit.add(
        bar(
            control(
                "← Back",
                false,
                () -> {
                  if (task == null) home();
                  else detail(task);
                })));
    Component heading =
        wrap(
            helpFirst ? "What do you need help with first?" : str(template, "title"),
            32,
            false,
            true,
            INK);
    pad(heading, 16, 18, 0);
    edit.add(heading);
    if (k.startsWith("answer-")) {
      for (Map item : rows(task, "items")) {
        if (k.equals("answer-" + ((Number) item.get("id")).longValue())) {
          Component question = wrap(str(item, "text"), 20, false, true, INK);
          pad(question, 0, 14, 0);
          edit.add(question);
          break;
        }
      }
    }
    if (k.equals("research")) {
      edit.add(
          wrap(
              "Edit the question below. The assistant will search the web and bring back sources"
                  + " for you to review.",
              16,
              false,
              false,
              INK));
    }
    boolean deleting = k.equals("delete");
    if (deleting) {
      Component warning =
          wrap(
              "Delete “"
                  + str(task, "original")
                  + "” and its steps, attachments and history? This cannot be undone in the app.",
              16,
              false,
              false,
              INK);
      pad(warning, 0, 16, 0);
      edit.add(warning);
    }
    if (k.equals("dropped")) {
      edit.add(
          wrap("Dropped tasks stay in your list with their history.", 16, false, false, MUTED));
    }
    Map<String, Component> inputs = new LinkedHashMap<>();
    for (Map field : rows(template, "properties")) {
      String name = str(field, "name");
      Component control;
      if ("checkbox".equals(str(field, "type"))) control = new CheckBox(str(field, "prompt"));
      else {
        edit.add(
            label(
                helpFirst && name.equals("text")
                    ? "What still needs to happen?"
                    : str(field, "prompt"),
                15,
                true,
                false,
                INK));
        TextField t = new TextField();
        t.setMaxSize(k.equals("research") ? 500 : 32000);
        field(t);
        if (k.equals("research")) t.setText(str(task, "researchQuery"));
        if (task != null && k.equals("edit") && name.equals("text"))
          t.setText(str(map(task, "suggestion"), "action"));
        if (task != null && k.equals("goal")) t.setText(str(task, "goal"));
        control = t;
      }
      inputs.put(name, control);
      edit.add(control);
      control.getAllStyles().setMarginBottom(px(12));
    }
    SpanLabel validation = wrap("", 15, true, false, INK);
    validation.setHidden(true);
    edit.add(validation);
    String[] lastBody = {null}, key = {null};
    edit.add(
        bar(
            control(
                deleting ? "Delete task" : k.equals("research") ? "Start search" : "Save",
                true,
                () -> {
                  Map<String, String> values = new LinkedHashMap<>();
                  for (String n : inputs.keySet()) {
                    Component c = inputs.get(n);
                    values.put(
                        n,
                        c instanceof CheckBox
                            ? String.valueOf(((CheckBox) c).isSelected())
                            : ((TextField) c).getText());
                  }
                  for (Map field : rows(template, "properties")) {
                    String name = str(field, "name");
                    if ("true".equalsIgnoreCase(str(field, "required"))
                        && values.get(name).trim().isEmpty()) {
                      validation.setText(
                          "Please enter a value for “" + str(field, "prompt") + "”.");
                      validation.setHidden(false);
                      inputs.get(name).requestFocus();
                      edit.revalidate();
                      return;
                    }
                  }
                  if (helpFirst)
                    values.put("text", "I need help first: " + values.get("text").trim());
                  String payload = Result.fromContent(values).toString();
                  if (!payload.equals(lastBody[0])) {
                    lastBody[0] = payload;
                    key[0] = Util.getUUID();
                  }
                  String revision =
                      task == null
                          ? null
                          : String.valueOf(((Number) task.get("revision")).intValue());
                  Map result = request(str(template, "target"), values, revision, key[0]);
                  if (result != null) {
                    if (deleting) {
                      feed = result;
                      home();
                      return;
                    }
                    if (task == null) tab = "Overview";
                    detail(result);
                  }
                })));
    f.show();
  }
}
