package com.raincheque;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(
    exclude = {
        org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration.class
    }
)
@EnableJpaAuditing
@EnableAsync
@EnableScheduling
public class RainChequeBackendApplication {
    public static void main(String[] args) {
        SpringApplication.run(RainChequeBackendApplication.class, args);
    }
}
