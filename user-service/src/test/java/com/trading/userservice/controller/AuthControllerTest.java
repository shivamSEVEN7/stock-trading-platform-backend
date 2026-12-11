package com.trading.userservice.controller;

import com.trading.userservice.dto.ApiResponse;
import com.trading.userservice.dto.LoginRequest;
import com.trading.userservice.dto.LoginResponse;
import com.trading.userservice.dto.RegisterRequest;
import com.trading.userservice.dto.RegisterResponse;
import com.trading.userservice.exception.RefreshTokenRotationException;
import com.trading.userservice.service.AuthService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@org.mockito.junit.jupiter.MockitoSettings(strictness = Strictness.LENIENT)
class AuthControllerTest {

    @Mock
    private AuthService authService;
    @Mock
    private HttpServletRequest request;
    @Mock
    private HttpServletResponse response;

    private AuthController controller;
    private String sessionId = "session-123";
    private String refreshToken = "refresh-token-value";

    @BeforeEach
    void setUp() {
        controller = new AuthController(authService);
    }

    // ==================== REGISTER ====================

    @Test
    void register_returnsCreatedWithResponse() {
        RegisterRequest req = new RegisterRequest("user", "First", "Last", LocalDate.of(1990, 1, 1), "email@example.com", "9876543210", "password123");
        RegisterResponse resp = new RegisterResponse(UUID.randomUUID().toString(), "user", "email@example.com");
        when(authService.registerUser(req)).thenReturn(resp);

        ResponseEntity<ApiResponse<RegisterResponse>> result = controller.register(req);

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(result.getBody()).isNotNull();
        assertThat(result.getBody().success()).isTrue();
        assertThat(result.getBody().data()).isEqualTo(resp);
    }

    // ==================== LOGIN ====================

    @Test
    void login_returnsOkWithCookiesAndBody() {
        LoginRequest req = new LoginRequest("user", "pass", true);
        LoginResponse loginResp = new LoginResponse("jwt", "Bearer", 900, "user-id", "user", List.of());
        AuthService.LoginResult result = new AuthService.LoginResult(
                loginResp, "raw-rt", Duration.ofSeconds(86400), sessionId, Duration.ofSeconds(86400)
        );
        when(authService.loginUser(req, request)).thenReturn(result);

        ResponseEntity<ApiResponse<LoginResponse>> responseEntity = controller.login(req, request, response);

        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(responseEntity.getBody().success()).isTrue();
        assertThat(responseEntity.getBody().data()).isEqualTo(loginResp);

        // Verify 2 cookies set via ResponseEntity headers (refreshToken + sessionId)
        List<String> setCookieHeaders = responseEntity.getHeaders().get(HttpHeaders.SET_COOKIE);
        assertThat(setCookieHeaders).hasSize(2);
        assertThat(setCookieHeaders.get(0)).contains("refreshToken=");
        assertThat(setCookieHeaders.get(1)).contains("sessionId=");
    }

    // ==================== REFRESH ====================

    @Test
    void refresh_withValidCookies_returnsNewTokensAndCookies() {
        Cookie rtCookie = new Cookie("refreshToken", refreshToken);
        Cookie sidCookie = new Cookie("sessionId", sessionId);
        when(request.getCookies()).thenReturn(new Cookie[]{rtCookie, sidCookie});

        LoginResponse loginResp = new LoginResponse("new-jwt", "Bearer", 900, "user-id", "user", List.of());
        AuthService.RefreshResult result = new AuthService.RefreshResult(
                loginResp, "new-raw-rt", Duration.ofSeconds(86400), Duration.ofSeconds(86400)
        );
        when(authService.refreshToken(eq(refreshToken), eq(sessionId), any(Instant.class))).thenReturn(result);

        ResponseEntity<ApiResponse<LoginResponse>> responseEntity = controller.refresh(request, response);

        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(responseEntity.getBody().success()).isTrue();
        assertThat(responseEntity.getBody().data().accessToken()).isEqualTo("new-jwt");
        // Verify 2 new cookies set via ResponseEntity headers
        List<String> setCookieHeaders = responseEntity.getHeaders().get(HttpHeaders.SET_COOKIE);
        assertThat(setCookieHeaders).hasSize(2);
        assertThat(setCookieHeaders.get(0)).contains("refreshToken=");
        assertThat(setCookieHeaders.get(1)).contains("sessionId=");
    }

    @Test
    void refresh_missingRefreshToken_returns401AndClearsCookies() {
        Cookie sidCookie = new Cookie("sessionId", sessionId);
        when(request.getCookies()).thenReturn(new Cookie[]{sidCookie});

        ResponseEntity<ApiResponse<LoginResponse>> responseEntity = controller.refresh(request, response);

        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(responseEntity.getBody().success()).isFalse();
        // Verify 2 cookies cleared
        verify(response, times(2)).addHeader(eq(HttpHeaders.SET_COOKIE), anyString());
    }

    @Test
    void refresh_missingSessionId_returns401AndClearsCookies() {
        Cookie rtCookie = new Cookie("refreshToken", refreshToken);
        when(request.getCookies()).thenReturn(new Cookie[]{rtCookie});

        ResponseEntity<ApiResponse<LoginResponse>> responseEntity = controller.refresh(request, response);

        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        // Verify 2 cookies cleared
        verify(response, times(2)).addHeader(eq(HttpHeaders.SET_COOKIE), anyString());
    }

    @Test
    void refresh_rotationException_returns401AndClearsCookies() {
        Cookie rtCookie = new Cookie("refreshToken", refreshToken);
        Cookie sidCookie = new Cookie("sessionId", sessionId);
        when(request.getCookies()).thenReturn(new Cookie[]{rtCookie, sidCookie});
        when(authService.refreshToken(anyString(), anyString(), any(Instant.class)))
                .thenThrow(new RefreshTokenRotationException("Concurrent refresh detected"));

        ResponseEntity<ApiResponse<LoginResponse>> responseEntity = controller.refresh(request, response);

        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(responseEntity.getBody().success()).isFalse();
        assertThat(responseEntity.getBody().error().code()).isEqualTo("TOKEN_ROTATION_FAILED");
        // Verify 2 cookies cleared
        verify(response, times(2)).addHeader(eq(HttpHeaders.SET_COOKIE), anyString());
    }

    @Test
    void refresh_unexpectedException_returns500AndClearsCookies() {
        Cookie rtCookie = new Cookie("refreshToken", refreshToken);
        Cookie sidCookie = new Cookie("sessionId", sessionId);
        when(request.getCookies()).thenReturn(new Cookie[]{rtCookie, sidCookie});
        when(authService.refreshToken(anyString(), anyString(), any(Instant.class)))
                .thenThrow(new RuntimeException("DB down"));

        ResponseEntity<ApiResponse<LoginResponse>> responseEntity = controller.refresh(request, response);

        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(responseEntity.getBody().success()).isFalse();
        assertThat(responseEntity.getBody().error().code()).isEqualTo("INTERNAL_ERROR");
        // Verify 2 cookies cleared
        verify(response, times(2)).addHeader(eq(HttpHeaders.SET_COOKIE), anyString());
    }

    // ==================== LOGOUT ====================

    @Test
    void logout_callsServiceAndClearsCookies() {
        Cookie sidCookie = new Cookie("sessionId", sessionId);
        when(request.getCookies()).thenReturn(new Cookie[]{sidCookie});

        ResponseEntity<ApiResponse<Void>> responseEntity = controller.logout(request, response);

        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(responseEntity.getBody().success()).isTrue();
        verify(authService).logout(eq(sessionId), any(Instant.class));
        // Verify 2 cookies cleared
        verify(response, times(2)).addHeader(eq(HttpHeaders.SET_COOKIE), anyString());
    }

    @Test
    void logout_noSessionCookie_stillClearsCookies() {
        when(request.getCookies()).thenReturn(new Cookie[]{});

        ResponseEntity<ApiResponse<Void>> responseEntity = controller.logout(request, response);

        assertThat(responseEntity.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(authService).logout(isNull(), any(Instant.class));
        // Verify 2 cookies cleared
        verify(response, times(2)).addHeader(eq(HttpHeaders.SET_COOKIE), anyString());
    }
}