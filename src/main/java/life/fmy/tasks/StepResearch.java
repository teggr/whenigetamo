package life.fmy.tasks;

import java.io.IOException;
import java.util.*;
import org.slf4j.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
    name = "spring.ai.model.chat",
    havingValue = "openai")
final class StepResearch {
  private static final Logger log = LoggerFactory.getLogger(StepResearch.class);
  private final ResearchStore store;
  private final TransactionTemplate tx;
  private final ResearchProvider provider;

  StepResearch(ResearchStore store, TransactionTemplate tx, ResearchProvider provider) {
    this.store = store;
    this.tx = tx;
    this.provider = provider;
  }

  @Scheduled(fixedDelayString = "${fmy.research-poll-ms:1500}")
  void tick() {
    var job = store.next();
    if (job == null) return;
    String id = job.id(), remote = job.remote();
    store.checkLater(id, 2);
    try {
      if (!job.waiting()) {
        var outcome = provider.cancel(remote, id);
        if (outcome == ResearchProvider.Outcome.SUCCESS) store.forgetRemote(id);
        return;
      }
      if (job.age() > 600 || !provider.configured()) {
        store.fail(id);
        return;
      }
      if (remote == null) {
        var response = provider.start(job.query(), id);
        if (!ok(response.outcome(), id)) return;
        String handle = response.remoteId();
        if (handle == null || !handle.matches("resp_[A-Za-z0-9_-]+")) {
          store.fail(id);
          return;
        }
        // A cancellation may arrive while the provider is accepting the request.
        store.remote(id, handle);
        return;
      }
      var response = provider.read(remote, id);
      if (!ok(response.outcome(), id)) return;
      switch (response.status()) {
        case "queued", "in_progress" -> {}
        case "completed" -> publish(id, response.findings());
        default -> store.fail(id);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (ResearchProvider.InvalidResult e) {
      store.fail(id);
    } catch (IOException e) {
      log.warn("Step research connection interrupted; retrying job {}", id);
    }
  }

  private boolean ok(ResearchProvider.Outcome outcome, String id) {
    if (outcome == ResearchProvider.Outcome.SUCCESS) return true;
    if (outcome == ResearchProvider.Outcome.FAILED) store.fail(id);
    else store.checkLater(id, 15);
    log.warn("Step research provider outcome {} for {}", outcome, id);
    return false;
  }

  void publish(String id, List<ResearchProvider.Finding> options) {
    tx.executeWithoutResult(s -> store.publish(id, options));
  }
}
