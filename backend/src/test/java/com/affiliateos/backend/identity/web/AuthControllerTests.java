package com.affiliateos.backend.identity.web;

import com.affiliateos.backend.identity.application.EmailVerificationService;
import com.affiliateos.backend.identity.application.EmailVerificationResendService;
import com.affiliateos.backend.identity.application.RefreshTokenLogoutService;
import com.affiliateos.backend.identity.application.RefreshTokenService;
import com.affiliateos.backend.identity.application.UserLoginService;
import com.affiliateos.backend.identity.application.UserRegistrationService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthControllerTests {

    private UserRegistrationService registrationService;
    private UserLoginService loginService;
    private RefreshTokenService refreshTokenService;
    private RefreshTokenLogoutService logoutService;
    private EmailVerificationService emailVerificationService;
    private EmailVerificationResendService emailVerificationResendService;

    private AuthController controller;

    @BeforeEach
    void setUp() {
        registrationService = mock(UserRegistrationService.class);
        loginService = mock(UserLoginService.class);
        refreshTokenService = mock(RefreshTokenService.class);
        logoutService = mock(RefreshTokenLogoutService.class);
        emailVerificationService = mock(EmailVerificationService.class);
        emailVerificationResendService =
                mock(EmailVerificationResendService.class);

        controller = new AuthController(
                registrationService,
                loginService,
                refreshTokenService,
                logoutService,
                emailVerificationService,
                emailVerificationResendService
        );
    }


    @Test
    void resendVerificationShouldReturnGenericAcceptedResponseAndUseRemoteAddress() {
        EmailVerificationResendRequest request =
                new EmailVerificationResendRequest("founder@example.com");

        HttpServletRequest servletRequest = mock(HttpServletRequest.class);
        when(servletRequest.getRemoteAddr()).thenReturn("192.0.2.10");

        ResponseEntity<RegistrationAcceptedResponse> response =
                controller.resendVerification(request, servletRequest);

        assertAll(
                () -> assertEquals(HttpStatus.ACCEPTED, response.getStatusCode()),
                () -> assertEquals("no-store", response.getHeaders().getCacheControl()),
                () -> assertEquals("no-cache", response.getHeaders().getFirst("Pragma")),
                () -> assertEquals(
                        RegistrationAcceptedResponse.generic(),
                        response.getBody()
                )
        );

        verify(emailVerificationResendService)
                .resendVerification("founder@example.com", "192.0.2.10");
    }

    @Test
    void emailVerificationShouldReturnNoContentAndPreventCaching() {
        EmailVerificationRequest request =
                new EmailVerificationRequest("valid-verification-token");

        ResponseEntity<Void> response =
                controller.verifyEmail(request);

        assertAll(
                () -> assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode()),
                () -> assertEquals("no-store", response.getHeaders().getCacheControl()),
                () -> assertEquals("no-cache", response.getHeaders().getFirst("Pragma")),
                () -> assertEquals(null, response.getBody())
        );

        org.mockito.Mockito.verify(emailVerificationService)
                .verify("valid-verification-token");
    }

    @Test
    void loginResponseShouldPreventCaching() {
        UserLoginRequest request =
                new UserLoginRequest("founder@example.com", "Test-Password-2026!");

        UserLoginResponse loginResponse = new UserLoginResponse(
                UUID.randomUUID(),
                "founder@example.com",
                "access-token",
                "Bearer",
                600,
                "refresh-token",
                2592000
        );

        when(loginService.login(request)).thenReturn(loginResponse);

        ResponseEntity<UserLoginResponse> response = controller.login(request);

        assertAll(
                () -> assertEquals(HttpStatus.OK, response.getStatusCode()),
                () -> assertEquals("no-store", response.getHeaders().getCacheControl()),
                () -> assertEquals("no-cache", response.getHeaders().getFirst("Pragma"))
        );
    }

    @Test
    void refreshResponseShouldPreventCaching() {
        RefreshTokenRequest request = new RefreshTokenRequest("refresh-token");

        RefreshTokenResponse refreshResponse = new RefreshTokenResponse(
                "access-token",
                "Bearer",
                600,
                "new-refresh-token",
                2592000
        );

        when(refreshTokenService.refresh("refresh-token"))
                .thenReturn(refreshResponse);

        ResponseEntity<RefreshTokenResponse> response =
                controller.refresh(request);

        assertAll(
                () -> assertEquals(HttpStatus.OK, response.getStatusCode()),
                () -> assertEquals("no-store", response.getHeaders().getCacheControl()),
                () -> assertEquals("no-cache", response.getHeaders().getFirst("Pragma"))
        );
    }
}
