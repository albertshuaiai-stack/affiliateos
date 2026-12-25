package com.affiliateos.backend.identity.web;

import com.affiliateos.backend.identity.application.InvalidEmailVerificationTokenException;
import com.affiliateos.backend.identity.application.InvalidCredentialsException;
import com.affiliateos.backend.identity.application.EmailVerificationService;
import com.affiliateos.backend.identity.application.EmailVerificationResendService;
import com.affiliateos.backend.identity.application.EmailVerificationResendRateLimitUnavailableException;
import com.affiliateos.backend.identity.application.InvalidRefreshTokenException;
import com.affiliateos.backend.identity.application.RefreshTokenLogoutService;
import com.affiliateos.backend.identity.application.RefreshTokenService;
import com.affiliateos.backend.identity.application.UserLoginService;
import com.affiliateos.backend.identity.application.UserRegistrationService;
import com.affiliateos.backend.platform.exception.ApiExceptionHandler;
import com.affiliateos.backend.platform.security.ApiSecurityErrorHandler;
import com.affiliateos.backend.platform.security.SecurityConfiguration;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;

import org.springframework.dao.DataIntegrityViolationException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = AuthController.class)
@Import({
        SecurityConfiguration.class,
        ApiSecurityErrorHandler.class,
        ApiExceptionHandler.class
})
class AuthHttpSecurityIntegrationTests {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserRegistrationService registrationService;

    @MockitoBean
    private UserLoginService loginService;

    @MockitoBean
    private RefreshTokenService refreshTokenService;

    @MockitoBean
    private RefreshTokenLogoutService logoutService;

    @MockitoBean
    private EmailVerificationService emailVerificationService;

    @MockitoBean
    private EmailVerificationResendService emailVerificationResendService;

    @MockitoBean
    private JwtDecoder jwtDecoder;


    @Test
    void successfulAndDuplicateEmailRegistrationShouldHaveIdenticalHttpResponses()
            throws Exception {

        MvcResult successfulRegistration = performRegistration();

        ConstraintViolationException hibernateException =
                new ConstraintViolationException(
                        "Duplicate email",
                        new SQLException("duplicate key", "23505"),
                        "uk_users_email_lower"
                );

        doThrow(new DataIntegrityViolationException(
                "Registration conflict",
                hibernateException
        )).when(registrationService).register(any(UserRegistrationRequest.class));

        MvcResult duplicateRegistration = performRegistration();

        assertRegistrationResponsesEqual(
                successfulRegistration,
                duplicateRegistration
        );

        verify(registrationService, times(2))
                .register(any(UserRegistrationRequest.class));
    }

    @Test
    void registrationWithDifferentDatabaseConstraintShouldRemainConflict()
            throws Exception {

        ConstraintViolationException hibernateException =
                new ConstraintViolationException(
                        "Duplicate workspace slug",
                        new SQLException("duplicate key", "23505"),
                        "uk_workspaces_slug"
                );

        doThrow(new DataIntegrityViolationException(
                "Workspace conflict",
                hibernateException
        )).when(registrationService).register(any(UserRegistrationRequest.class));

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRegistrationRequest()))
                .andExpect(status().isConflict())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
    }

    private MvcResult performRegistration() throws Exception {
        return mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRegistrationRequest()))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.message").value(
                        "If the request can be processed, further instructions will be provided."
                ))
                .andReturn();
    }

    private String validRegistrationRequest() {
        return """
                {
                  "email": "registration@example.com",
                  "displayName": "Registration User",
                  "password": "Strong-Password-2026!",
                  "workspaceName": "Registration Workspace"
                }
                """;
    }

    private void assertRegistrationResponsesEqual(
            MvcResult expected,
            MvcResult actual
    ) throws Exception {

        assertEquals(
                expected.getResponse().getStatus(),
                actual.getResponse().getStatus()
        );

        assertEquals(
                expected.getResponse().getContentType(),
                actual.getResponse().getContentType()
        );

        assertEquals(
                expected.getResponse().getHeader("Cache-Control"),
                actual.getResponse().getHeader("Cache-Control")
        );

        assertEquals(
                expected.getResponse().getHeader("Pragma"),
                actual.getResponse().getHeader("Pragma")
        );

        assertEquals(
                expected.getResponse().getContentAsString(),
                actual.getResponse().getContentAsString()
        );
    }

    @Test
    void loginFailureShouldReturnGenericUnauthorizedProblem()
            throws Exception {

        doThrow(new InvalidCredentialsException())
                .when(loginService)
                .login(any(UserLoginRequest.class));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "unknown@example.com",
                                  "password": "Wrong-Password-2026!"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON
                ))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Authentication failed"))
                .andExpect(jsonPath("$.detail").value(
                        "Invalid email or password."
                ))
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }


    @Test
    void differentLoginFailureCausesShouldHaveIdenticalHttpResponses()
            throws Exception {

        doThrow(new InvalidCredentialsException())
                .when(loginService)
                .login(any(UserLoginRequest.class));

        MvcResult unknownEmail = performLoginFailure(
                "unknown@example.com",
                "Wrong-Password-2026!"
        );

        MvcResult incorrectPassword = performLoginFailure(
                "existing@example.com",
                "Incorrect-Password-2026!"
        );

        MvcResult inactiveUser = performLoginFailure(
                "inactive@example.com",
                "Correct-Password-2026!"
        );

        assertLoginFailureResponsesEqual(unknownEmail, incorrectPassword);
        assertLoginFailureResponsesEqual(unknownEmail, inactiveUser);

        verify(loginService, times(3)).login(any(UserLoginRequest.class));
    }

    private MvcResult performLoginFailure(
            String email,
            String password
    ) throws Exception {

        String requestBody = """
                {
                  "email": "%s",
                  "password": "%s"
                }
                """.formatted(email, password);

        return mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isUnauthorized())
                .andReturn();
    }

    private void assertLoginFailureResponsesEqual(
            MvcResult expected,
            MvcResult actual
    ) throws Exception {

        assertEquals(
                expected.getResponse().getStatus(),
                actual.getResponse().getStatus()
        );

        assertEquals(
                expected.getResponse().getContentType(),
                actual.getResponse().getContentType()
        );

        assertEquals(
                expected.getResponse().getHeader("Cache-Control"),
                actual.getResponse().getHeader("Cache-Control")
        );

        assertEquals(
                expected.getResponse().getHeader("Pragma"),
                actual.getResponse().getHeader("Pragma")
        );

        assertEquals(
                expected.getResponse().getContentAsString(),
                actual.getResponse().getContentAsString()
        );
    }

    @Test
    void refreshFailureShouldReturnGenericUnauthorizedProblem()
            throws Exception {

        doThrow(new InvalidRefreshTokenException())
                .when(refreshTokenService)
                .refresh("invalid-refresh-token");

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "refreshToken": "invalid-refresh-token"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON
                ))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Refresh token rejected"))
                .andExpect(jsonPath("$.detail").value(
                        "Refresh token is invalid or expired."
                ))
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
    }

    @Test
    void logoutSuccessShouldReturnNoContentAndPreventCaching()
            throws Exception {

        doNothing().when(logoutService).logout("valid-refresh-token");

        mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "refreshToken": "valid-refresh-token"
                                }
                                """))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(content().string(""));
    }

    @Test
    void invalidLoginRequestShouldReturnValidationFailure()
            throws Exception {

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "not-an-email",
                                  "password": "some-password"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void anonymousEmailVerificationShouldReturnNoContentAndPreventCaching()
            throws Exception {

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "token": "valid-verification-token"
                                }
                                """))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(content().string(""));

        verify(emailVerificationService)
                .verify("valid-verification-token");
    }

    @Test
    void invalidEmailVerificationTokenShouldReturnGenericBadRequest()
            throws Exception {

        doThrow(new InvalidEmailVerificationTokenException())
                .when(emailVerificationService)
                .verify("invalid-verification-token");

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "token": "invalid-verification-token"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON
                ))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Email verification failed"))
                .andExpect(jsonPath("$.detail").value(
                        "The verification link is invalid or expired."
                ))
                .andExpect(jsonPath("$.code").value(
                        "INVALID_EMAIL_VERIFICATION_TOKEN"
                ));

        verify(emailVerificationService)
                .verify("invalid-verification-token");
    }

    @Test
    void blankEmailVerificationTokenShouldReturnValidationFailure()
            throws Exception {

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "token": "   "
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        org.mockito.Mockito.verifyNoInteractions(emailVerificationService);
    }

    @Test
    void malformedEmailVerificationRequestShouldReturnMalformedRequest()
            throws Exception {

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Malformed request"))
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        org.mockito.Mockito.verifyNoInteractions(emailVerificationService);
    }


    @Test
    void missingEmailVerificationTokenShouldReturnValidationFailure()
            throws Exception {

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        org.mockito.Mockito.verifyNoInteractions(emailVerificationService);
    }

    @Test
    void emailVerificationEndpointShouldNotAllowAnonymousGetRequests()
            throws Exception {

        mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .get("/api/v1/auth/verify-email")
                )
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Authentication required"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        org.mockito.Mockito.verifyNoInteractions(emailVerificationService);
    }



    @Test
    void anonymousResendVerificationShouldReturnGenericAcceptedResponse()
            throws Exception {

        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .with(request -> {
                            request.setRemoteAddr("192.0.2.10");
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "founder@example.com"
                                }
                                """))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.message").value(
                        "If the request can be processed, further instructions will be provided."
                ));

        verify(emailVerificationResendService)
                .resendVerification("founder@example.com", "192.0.2.10");
    }

    @Test
    void resendVerificationRateLimitUnavailableShouldReturnGenericServiceUnavailable()
            throws Exception {

        doThrow(new EmailVerificationResendRateLimitUnavailableException(
                new RuntimeException(
                        "redis.internal.example.com secret-detail"
                )
        )).when(emailVerificationResendService)
                .resendVerification("founder@example.com", "192.0.2.10");

        MvcResult result = mockMvc.perform(
                        post("/api/v1/auth/resend-verification")
                                .with(request -> {
                                    request.setRemoteAddr("192.0.2.10");
                                    return request;
                                })
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "email": "founder@example.com"
                                        }
                                        """)
                )
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON
                ))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.title").value(
                        "Service temporarily unavailable"
                ))
                .andExpect(jsonPath("$.code").value(
                        "RATE_LIMIT_SERVICE_UNAVAILABLE"
                ))
                .andReturn();

        org.junit.jupiter.api.Assertions.assertFalse(
                result.getResponse().getContentAsString()
                        .contains("redis.internal.example.com")
        );

        org.junit.jupiter.api.Assertions.assertFalse(
                result.getResponse().getContentAsString()
                        .contains("secret-detail")
        );
    }

    @Test
    void invalidResendVerificationEmailShouldReturnValidationFailure()
            throws Exception {

        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "not-an-email"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        org.mockito.Mockito.verifyNoInteractions(emailVerificationResendService);
    }

    @Test
    void blankResendVerificationEmailShouldReturnValidationFailure()
            throws Exception {

        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "   "
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        org.mockito.Mockito.verifyNoInteractions(emailVerificationResendService);
    }

    @Test
    void missingResendVerificationEmailShouldReturnValidationFailure()
            throws Exception {

        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        org.mockito.Mockito.verifyNoInteractions(emailVerificationResendService);
    }

    @Test
    void malformedResendVerificationRequestShouldReturnMalformedRequest()
            throws Exception {

        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Malformed request"))
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        org.mockito.Mockito.verifyNoInteractions(emailVerificationResendService);
    }

    @Test
    void resendVerificationEndpointShouldNotAllowAnonymousGetRequests()
            throws Exception {

        mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .get("/api/v1/auth/resend-verification")
                )
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Authentication required"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        org.mockito.Mockito.verifyNoInteractions(emailVerificationResendService);
    }

}
