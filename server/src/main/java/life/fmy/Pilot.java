package life.fmy;

import java.time.*;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;

@SpringBootApplication
@EnableScheduling
public class Pilot {
  public static void main(String[] args) {
    SpringApplication.run(Pilot.class, args);
  }

  @Bean
  Clock clock() {
    return Clock.system(ZoneId.of("Europe/London"));
  }

  @Bean
  SecurityFilterChain security(HttpSecurity http) throws Exception {
    return http.authorizeHttpRequests(a -> a.anyRequest().authenticated())
        .formLogin(f -> f.defaultSuccessUrl("/", true))
        .exceptionHandling(
            e ->
                e.defaultAuthenticationEntryPointFor(
                    (req, res, ex) -> res.sendError(401), new AntPathRequestMatcher("/api/**")))
        .requestCache(c -> c.disable())
        .build();
  }
}
