package life.fmy.attention;

import java.time.*;
import java.util.*;

/** Ordering and timing rules for deciding what needs attention next. */
public final class AttentionPolicy {
  private AttentionPolicy() {}

  enum Kind {
    DEADLINE("External deadline"),
    SUGGESTED("Suggested date"),
    FOLLOW_UP("Follow-up"),
    TODAY("Suggested today");
    final String label;

    Kind(String label) {
      this.label = label;
    }
  }

  record Timing(Kind kind, LocalDate day) {
    String label() {
      return kind.label + " · " + day;
    }
  }

  public static List<Map<String, Object>> rank(
      List<TaskSnapshot> snapshots, LocalDate today, boolean ai) {
    var rows = new ArrayList<Map<String, Object>>();
    for (var snapshot : snapshots) {
      long id = snapshot.id();
      var task = new LinkedHashMap<String, Object>();
      task.put("id", id);
      task.put("revision", snapshot.revision());
      task.put("original", snapshot.original());
      task.put("goal", snapshot.goal());
      task.put("state", snapshot.state());
      task.put("deadline", snapshot.deadline());
      task.put("next_item", snapshot.nextItem());
      var items = snapshot.steps().stream().filter(i -> !i.done()).toList();
      var dates = new TreeSet<String>();
      var timing = new ArrayList<Timing>();
      var waits = new ArrayList<String>();
      String firstAction = null,
          firstDue = null,
          sortFollow = null,
          sortAction = (String) task.get("deadline");
      if (sortAction != null && sortAction.isBlank()) sortAction = null;
      if (sortAction != null) {
        dates.add(sortAction);
        timing.add(new Timing(Kind.DEADLINE, LocalDate.parse(sortAction)));
      }
      String firstWait = null;
      for (var i : items) {
        String day = i.day(), owner = i.owner(), text = i.text();
        if (day != null && day.isBlank()) day = null;
        if (day != null) {
          dates.add(day);
          timing.add(
              new Timing(owner.isEmpty() ? Kind.SUGGESTED : Kind.FOLLOW_UP, LocalDate.parse(day)));
        }
        if (!owner.isEmpty()) {
          String waiting = owner + " · " + text;
          waits.add(waiting);
          if (firstWait == null) firstWait = waiting;
          if (day != null && (sortFollow == null || day.compareTo(sortFollow) < 0)) {
            sortFollow = day;
            if (day.compareTo(today.toString()) <= 0) firstDue = "Follow up with " + waiting;
          }
        } else {
          if (firstAction == null || Objects.equals(i.id(), snapshot.nextItem()))
            firstAction = text;
          if (day != null && (sortAction == null || day.compareTo(sortAction) < 0))
            sortAction = day;
        }
      }

      boolean closed = !"open".equals(task.get("state"));
      int rank = 1;
      if (closed) rank = 3;
      else if (firstDue != null) rank = 0;
      else if (firstAction == null && firstWait != null && sortAction == null) rank = 2;
      String researchState = snapshot.researchStatus();
      if (!closed && firstDue == null && researchState.equals("waiting")) rank = 2;
      if (!closed && researchState.equals("review") && rank == 2) rank = 1;
      if (rank == 1 && dates.isEmpty()) {
        dates.add(today.toString());
        timing.add(new Timing(Kind.TODAY, today));
      }
      String next = "Choose a next step";
      if (closed) next = "Goal " + task.get("state");
      else if (firstDue != null) next = firstDue;
      else if ("ready".equals(snapshot.suggestionStatus())) next = snapshot.suggestionAction();
      else if (firstAction != null) next = firstAction;
      else if (firstWait != null) next = "Waiting on " + firstWait;
      if (!closed && firstDue == null) {
        if (researchState.equals("waiting"))
          next = "Waiting for the assistant · Researching this step";
        if (researchState.equals("review")) next = "Ready for your review · Choose a result";
        if (researchState.equals("failed")) next = "Research needs attention";
        if (researchState.equals("empty")) next = "No sourced results · Refine search";
      }
      task.put("suggestionPending", ai && !closed && "queued".equals(snapshot.suggestionStatus()));
      task.put("researchState", researchState);
      task.put("next", next);
      task.put("handoffs", waits);
      task.put("timing", timing);
      task.put("dateLabels", timing.stream().map(Timing::label).toList());
      task.put("dates", dates);
      task.put("rank", rank);
      task.put(
          "sortDay",
          Objects.toString(rank == 0 || rank == 2 ? sortFollow : sortAction, "9999-12-31"));
      rows.add(task);
    }
    rows.sort(
        Comparator.<Map<String, Object>, Integer>comparing(r -> (Integer) r.get("rank"))
            .thenComparing(r -> (String) r.get("sortDay"))
            .thenComparingLong(r -> ((Number) r.get("id")).longValue()));
    return rows;
  }
}
