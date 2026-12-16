package life.fmy.tasks;

import static life.fmy.shared.ApplicationError.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Coordinates evidence changes with task revision, history, suggestions and replay protection. */
@Service
public class TaskEdits {
  private final Tasks tasks;

  public TaskEdits(Tasks tasks) {
    this.tasks = tasks;
  }

  @Transactional
  public void changeEvidence(
      long id, int rev, String key, String fingerprint, String event, Runnable change) {
    if (tasks.replay(key, fingerprint) != null) return;
    var task = tasks.task(id);
    if (tasks.revision(task) != rev || !"open".equals(task.get("state"))) throw conflict();
    change.run();
    tasks.advance(id, rev, event, key, fingerprint, true);
  }
}
