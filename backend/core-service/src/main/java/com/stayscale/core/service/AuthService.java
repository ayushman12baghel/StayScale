package com.stayscale.core.service;

import com.stayscale.core.dto.auth.AuthResponse;
import com.stayscale.core.dto.auth.DemoAccountResponse;
import com.stayscale.core.dto.auth.LoginRequest;
import com.stayscale.core.dto.auth.RegisterRequest;
import com.stayscale.core.dto.auth.UserProfileResponse;
import com.stayscale.core.exception.InventoryConflictException;
import com.stayscale.core.exception.UnauthorizedException;
import com.stayscale.core.experiment.ExperimentService;
import com.stayscale.core.experiment.ExperimentService.ExperimentAssignment;
import com.stayscale.core.repository.UserRepository;
import com.stayscale.core.repository.UserRepository.UserRow;
import com.stayscale.core.security.AuthenticatedUser;
import com.stayscale.core.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Handles traveler registration, BCrypt credential validation, stateless JWT issuance,
 * and deterministic A/B cohort exposure for signed-in users.
 */
@Service
public class AuthService {

    public static final String DEMO_PASSWORD = "stayscale123";
    public static final List<String> DEMO_USER_IDS = List.of("usr_demo_ayush", "usr_demo_priya");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final ExperimentService experimentService;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            ExperimentService experimentService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.experimentService = experimentService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest req) {
        String normalizedEmail = req.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new InventoryConflictException("An account with email '" + normalizedEmail + "' already exists");
        }

        String userId = "usr_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String passwordHash = passwordEncoder.encode(req.password());
        UserRow created = userRepository.insertUser(
                userId,
                normalizedEmail,
                req.fullName().trim(),
                passwordHash,
                "TRAVELER"
        );
        return issueAuthResponse(created);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest req) {
        String normalizedEmail = req.email().trim().toLowerCase(Locale.ROOT);
        UserRow user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new UnauthorizedException("Invalid email or password"));

        if (!passwordEncoder.matches(req.password(), user.passwordHash())) {
            throw new UnauthorizedException("Invalid email or password");
        }
        return issueAuthResponse(user);
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getProfile(AuthenticatedUser authUser) {
        if (authUser == null) {
            throw new UnauthorizedException("Authentication required");
        }
        UserRow row = userRepository.findById(authUser.id())
                .orElse(new UserRow(
                        authUser.id(),
                        authUser.email(),
                        authUser.fullName(),
                        "",
                        authUser.role(),
                        Instant.now()
                ));
        return toProfile(row);
    }

    @Transactional(readOnly = true)
    public List<DemoAccountResponse> listDemoAccounts() {
        return userRepository.findByIdsOrdered(DEMO_USER_IDS).stream()
                .map(row -> {
                    ExperimentAssignment assignment = experimentService.assignRanking(row.id());
                    return new DemoAccountResponse(
                            row.id(),
                            row.email(),
                            row.fullName(),
                            DEMO_PASSWORD,
                            assignment.variant().name(),
                            assignment.bucket(),
                            assignment.strategyDescription()
                    );
                })
                .toList();
    }

    private AuthResponse issueAuthResponse(UserRow row) {
        AuthenticatedUser principal = new AuthenticatedUser(row.id(), row.email(), row.fullName(), row.role());
        String token = jwtService.generateToken(principal);
        return new AuthResponse(token, "Bearer", jwtService.getTokenTtlSeconds(), toProfile(row));
    }

    private UserProfileResponse toProfile(UserRow row) {
        ExperimentAssignment assignment = experimentService.assignRanking(row.id());
        return new UserProfileResponse(
                row.id(),
                row.email(),
                row.fullName(),
                row.role(),
                assignment.experimentId(),
                assignment.variant().name(),
                assignment.bucket(),
                row.createdAt()
        );
    }
}
