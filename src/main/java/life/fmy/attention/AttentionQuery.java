package life.fmy.attention;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AttentionQuery {
  private final AttentionSource queries;
  private final Clock clock;

  public AttentionQuery(AttentionSource queries, Clock clock) {
    this.queries = queries;
    this.clock = clock;
  }

  public record Feed(LocalDate today, List<Map<String, Object>> tasks) {}

  @Transactional(readOnly = true)
  public Feed list(boolean ai) {
    LocalDate today = LocalDate.now(clock);
    return new Feed(today, AttentionPolicy.rank(queries.attention(), today, ai));
  }
}
