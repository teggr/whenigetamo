package life.fmy;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.*;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableScheduling
public class Pilot {
  public static void main(String[] args) throws IOException {
    // SQLite needs its parent directory before Flyway opens the first connection.
    Path local = Path.of(".local");
    if (local.getFileSystem().supportedFileAttributeViews().contains("posix"))
      Files.createDirectories(
          local,
          PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    else Files.createDirectories(local);
    SpringApplication.run(Pilot.class, args);
  }

  @Bean
  Clock clock() {
    return Clock.system(ZoneId.of("Europe/London"));
  }

  @Bean
  SecurityFilterChain security(HttpSecurity http) throws Exception {
    // Keep browser write protection for the local app without requiring a user account.
    return http.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
        .logout(AbstractHttpConfigurer::disable)
        .requestCache(AbstractHttpConfigurer::disable)
        .build();
  }
}
