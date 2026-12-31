package com.urlshortener.auth.common;

import com.urlshortener.auth.auth.UserEntity;
import com.urlshortener.auth.auth.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Component
@Profile("demo")
public class DemoUserSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoUserSeeder.class);

    public static final UUID DEMO_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final String demoEmail;
    private final String demoPassword;

    public DemoUserSeeder(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            Clock clock,
            @Value("${demo.user.email:demo@urlshortener.local}") String demoEmail,
            @Value("${demo.user.password:DemoPass123!}") String demoPassword
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.demoEmail = demoEmail;
        this.demoPassword = demoPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (userRepository.existsByEmail(demoEmail)) {
            return;
        }
        UserEntity demoUser = new UserEntity(
                DEMO_USER_ID,
                demoEmail,
                passwordEncoder.encode(demoPassword),
                Instant.now(clock)
        );
        userRepository.save(demoUser);
        log.info("Seeded demo user {} (id={})", demoEmail, DEMO_USER_ID);
    }
}
