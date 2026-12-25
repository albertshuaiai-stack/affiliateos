package com.affiliateos.backend.identity.web;

import com.affiliateos.backend.identity.application.EmailVerificationService;
import com.affiliateos.backend.identity.application.EmailVerificationResendService;
import com.affiliateos.backend.identity.application.RefreshTokenLogoutService;
import com.affiliateos.backend.identity.application.RefreshTokenService;
import com.affiliateos.backend.identity.application.UserLoginService;
import com.affiliateos.backend.identity.application.UserRegistrationService;

import jakarta.validation.Valid;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final UserRegistrationService registrationService;
    private final UserLoginService loginService;
    private final RefreshTokenService refreshTokenService;
    private final RefreshTokenLogoutService logoutService;
    private final EmailVerificationService emailVerificationService;
    private final EmailVerificationResendService emailVerificationResendService;

    public AuthController(
            UserRegistrationService registrationService,
            UserLoginService loginService,
            RefreshTokenService refreshTokenService,
            RefreshTokenLogoutService logoutService,
            EmailVerificationService emailVerificationService,
            EmailVerificationResendService emailVerificationResendService
    ) {
        this.registrationService = registrationService;
        this.loginService = loginService;
        this.refreshTokenService = refreshTokenService;
        this.logoutService = logoutService;
        this.emailVerificationService = emailVerificationService;
        this.emailVerificationResendService = emailVerificationResendService;
    }

    @PostMapping("/register")
    public ResponseEntity<RegistrationAcceptedResponse> register(
            @Valid @RequestBody UserRegistrationRequest request
    ) {
        registrationService.register(request);

        return ResponseEntity.accepted()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(RegistrationAcceptedResponse.generic());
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

    @PostMapping("/verify-email")
    public ResponseEntity<Void> verifyEmail(
            @Valid @RequestBody EmailVerificationRequest request
    ) {
        emailVerificationService.verify(request.token());

        return ResponseEntity.noContent()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .build();
    }

    @PostMapping("/resend-verification")
    public ResponseEntity<RegistrationAcceptedResponse> resendVerification(
            @Valid @RequestBody EmailVerificationResendRequest request,
            HttpServletRequest servletRequest
    ) {
        emailVerificationResendService.resendVerification(
                request.email(),
                servletRequest.getRemoteAddr()
        );

        return ResponseEntity.accepted()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(RegistrationAcceptedResponse.generic());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @Valid @RequestBody RefreshTokenRequest request
    ) {
        logoutService.logout(request.refreshToken());

        return ResponseEntity.noContent()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .build();
    }
}
