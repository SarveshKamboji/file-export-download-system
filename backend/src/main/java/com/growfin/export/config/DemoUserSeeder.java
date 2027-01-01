package com.growfin.export.config;

import com.growfin.export.repository.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@Profile("dev")
public class DemoUserSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoUserSeeder.class);

    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final SecurityProperties props;

    public DemoUserSeeder(
            AppUserRepository userRepository,
            PasswordEncoder passwordEncoder,
            SecurityProperties props) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (hasText(props.demoAdminPassword())) {
            userRepository.upsert("demo-user", passwordEncoder.encode(props.demoAdminPassword()), "ADMIN");
            log.info("Seeded dev ADMIN user 'demo-user'");
        }
        if (hasText(props.demoViewerPassword())) {
            userRepository.upsert("viewer-user", passwordEncoder.encode(props.demoViewerPassword()), "VIEWER");
            log.info("Seeded dev VIEWER user 'viewer-user'");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
