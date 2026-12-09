package life.fmy;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

@Configuration
class Account {
  @Bean
  UserDetailsService owner(@Value("${spring.security.user.password}") String password) {
    if (password.isBlank() || password.startsWith("${"))
      throw new IllegalArgumentException("Set FMY_PASSWORD before starting the pilot");
    return new InMemoryUserDetailsManager(
        User.withUsername("pilot")
            .password("{bcrypt}" + new BCryptPasswordEncoder().encode(password))
            .roles("OWNER")
            .build());
  }
}
