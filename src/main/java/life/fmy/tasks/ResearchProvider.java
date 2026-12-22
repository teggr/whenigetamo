package life.fmy.tasks;

import java.io.IOException;
import java.util.List;

/** External research boundary; providers have no task/database access. */
interface ResearchProvider {
  class InvalidResult extends IOException {
    InvalidResult(String message) {
      super(message);
    }
  }

  record Finding(String name, String summary, String source) {}

  enum Outcome {
    SUCCESS,
    RETRY,
    FAILED
  }

  record Reply(Outcome outcome, String remoteId, String status, List<Finding> findings) {}

  boolean configured();

  Reply start(String query, String requestId) throws IOException, InterruptedException;

  Reply read(String remote, String requestId) throws IOException, InterruptedException;

  Outcome cancel(String remote, String requestId) throws IOException, InterruptedException;
}
