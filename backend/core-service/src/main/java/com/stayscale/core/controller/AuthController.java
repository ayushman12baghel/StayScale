package com.stayscale.core.controller;

import com.stayscale.core.dto.auth.AuthResponse;
import com.stayscale.core.dto.auth.DemoAccountResponse;
import com.stayscale.core.dto.auth.LoginRequest;
import com.stayscale.core.dto.auth.RegisterRequest;
import com.stayscale.core.dto.auth.UserProfileResponse;
import com.stayscale.core.security.AuthenticatedUser;
import com.stayscale.core.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Multi-user authentication endpoints for traveler sign-up, login, profile inspection,
 * and demo quick-switch accounts.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @GetMapping("/me")
    public UserProfileResponse me(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return authService.getProfile(currentUser);
    }

    @GetMapping("/demo-accounts")
    public List<DemoAccountResponse> demoAccounts() {
        return authService.listDemoAccounts();
    }
}
