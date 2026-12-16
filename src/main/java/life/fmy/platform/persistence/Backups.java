package life.fmy.platform.persistence;

import java.nio.file.*;
import java.time.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class Backups {
  private final JdbcTemplate db;
  private final Clock clock;
  private final Path directory;

  public Backups(
      JdbcTemplate db, Clock clock, @Value("${FMY_BACKUPS:.local/backups}") Path directory) {
    this.db = db;
    this.clock = clock;
    this.directory = directory;
  }

  @Scheduled(initialDelay = 20000, fixedDelay = 3600000)
  public void daily() throws java.io.IOException {
    Files.createDirectories(directory);
    Path destination = directory.resolve("pilot-" + LocalDate.now(clock) + ".sqlite");
    if (Files.exists(destination)) return;
    Path temp = Files.createTempFile(directory, "backup-", ".partial");
    try {
      db.update("vacuum into ?", temp.toAbsolutePath().toString());
      Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE);
    } finally {
      Files.deleteIfExists(temp);
    }
  }
}
