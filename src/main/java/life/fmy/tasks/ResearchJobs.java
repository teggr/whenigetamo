package life.fmy.tasks;

import java.util.*;

final class ResearchJobs {
  private final ResearchStore store;

  ResearchJobs(ResearchStore store) {
    this.store = store;
  }

  Map<String, Object> latest(long id) {
    return store.latest(id);
  }

  List<Map<String, Object>> options(Object id) {
    return store.options(id);
  }

  void commands(
      Map<String, Tasks.Action> actions, long id, Map<String, Object> task, boolean enabled) {
    var job = latest(id);
    String state = Objects.toString(job.get("status"), "");
    if (state.equals("waiting") || state.equals("review")) {
      actions.put(
          "cancel-research",
          new Tasks.Action(state.equals("waiting") ? "Cancel search" : "Discard results"));
      if (state.equals("review"))
        for (var option : options(job.get("id")))
          actions.put(
              "pick-result-" + option.get("slot"),
              new Tasks.Action("Choose " + option.get("name")));
    } else if (enabled) {
      var targets = store.targets(id, ((Number) task.get("revision")).intValue());
      for (String target : targets)
        actions.put(target, new Tasks.Action("Research this step", "query"));
    }
  }

  void cancel(long id) {
    store.cancel(id);
  }

  void cancelObsolete(long id) {
    store.cancelObsolete(id);
  }

  long currentItem(long id) {
    return store.currentItem(id);
  }

  String start(long id, long item, String query) {
    store.start(id, item, query);
    return "Asked the assistant to research · " + query;
  }

  record Selection(long item, String name, String summary, String source) {}

  Selection choose(long id, int slot) {
    return store.choose(id, slot);
  }
}
