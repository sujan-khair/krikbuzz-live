package com.krikbuzz.config;

import com.krikbuzz.model.Match;
import com.krikbuzz.model.Role;
import com.krikbuzz.model.User;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class DataInitializer implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final UserRepository userRepository;
    private final MatchRepository matchRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${krikbuzz.admin.email:admin@krikbuzz.live}")
    private String adminEmail;
    @Value("${krikbuzz.admin.password:Admin@123}")
    private String adminPassword;
    @Value("${krikbuzz.admin.name:Match Referee Admin}")
    private String adminName;
    @Value("${krikbuzz.simulator.match-id:demo}")
    private String demoMatchId;
    @Value("${krikbuzz.simulator.overs-per-innings:5}")
    private int oversLimit;

    public DataInitializer(UserRepository userRepository,
                           MatchRepository matchRepository,
                           PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.matchRepository = matchRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        if (!userRepository.existsByEmailIgnoreCase(adminEmail)) {
            try {
                User admin = new User();
                admin.setEmail(adminEmail.toLowerCase());
                admin.setName(adminName);
                admin.setPasswordHash(passwordEncoder.encode(adminPassword));
                admin.setRole(Role.ADMIN);
                userRepository.save(admin);
                log.info("Seeded default ADMIN user: {}", adminEmail);
            } catch (DataIntegrityViolationException e) {
                log.info("Default ADMIN user already seeded by another instance: {}", adminEmail);
            }
        }

        if (!matchRepository.existsById(demoMatchId)) {
            try {
                Match demo = new Match();
                demo.setId(demoMatchId);
                demo.setTitle("IND vs AUS — T20 Super Thriller (Live Demo)");
                demo.setTeamA("India");
                demo.setTeamAShort("IND");
                demo.setTeamB("Australia");
                demo.setTeamBShort("AUS");
                demo.setVenue("Wankhede Stadium, Mumbai");
                demo.setStatus("LIVE");
                demo.setOversLimit(oversLimit);
                demo.setCurrentInnings(1);
                demo.setLastSeq(0);
                demo.setCycleNumber(1);
                matchRepository.save(demo);
                log.info("Seeded always-live demo match with id='{}'", demoMatchId);
            } catch (DataIntegrityViolationException e) {
                log.info("Demo match already seeded by another instance: {}", demoMatchId);
            }
        }
    }
}
