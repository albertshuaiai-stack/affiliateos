package com.affiliateos.backend.identity.web;

import com.affiliateos.backend.identity.application.RefreshTokenLogoutService;
import com.affiliateos.backend.identity.application.RefreshTokenService;
import com.affiliateos.backend.identity.application.UserLoginService;
import com.affiliateos.backend.identity.application.UserRegistrationService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final UserRegistrationService registrationService;
    private final UserLoginService loginService;
    private final RefreshTokenService refreshTokenService;
    private final RefreshTokenLogoutService logoutService;

    public AuthController(
            UserRegistrationService registrationService,
            UserLoginService loginService,
            RefreshTokenService refreshTokenService,
            RefreshTokenLogoutService logoutService
    ) {
        this.registrationService = registrationService;
        this.loginService = loginService;
        this.refreshTokenService = refreshTokenService;
        this.logoutService = logoutService;
    }

    @PostMapping("/register")
    public ResponseEntity<UserRegistrationResponse> register(
            @Valid @RequestBody UserRegistrationRequest request
    ) {
        UserRegistrationResponse response =
                registrationService.register(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    @PostMapping("/login")
    public ResponseEntity<UserLoginResponse> login(
            @Valid @RequestBody UserLoginRequest request
    ) {
        UserLoginResponse response = loginService.login(request);

        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(response);
    }

    @PostMapping("/refresh")
    public ResponseEntity<RefreshTokenResponse> refresh(
            @Valid @RequestBody RefreshTokenRequest request
    ) {
        RefreshTokenResponse response =
                refreshTokenService.refresh(request.refreshToken());

        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(response);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @Valid @RequestBody RefreshTokenRequest request
    ) {
        logoutService.logout(request.refreshToken());

        return ResponseEntity.noContent().build();
    }
}
