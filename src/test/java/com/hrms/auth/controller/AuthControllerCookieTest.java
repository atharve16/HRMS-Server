package com.hrms.auth.controller;

import com.hrms.auth.AuthTestProperties;
import com.hrms.auth.dto.AuthenticatedUserResponse;
import com.hrms.auth.dto.AuthenticationResponse;
import com.hrms.auth.dto.VerifyOtpRequest;
import com.hrms.auth.entity.UserRole;
import com.hrms.auth.entity.UserStatus;
import com.hrms.auth.service.AuthenticationService;
import com.hrms.auth.service.OtpRateLimiter;
import com.hrms.auth.service.RefreshCookieService;
import com.hrms.common.exceptions.ApiException;
import com.hrms.common.exceptions.ErrorCode;
import com.hrms.common.responses.ClockSource;
import com.hrms.config.AuthProperties;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthControllerCookieTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC);
    private final AuthProperties properties = productionCookieProperties();
    private final AuthenticationService authentication = mock(AuthenticationService.class);
    private final RefreshCookieService cookies = new RefreshCookieService(properties);
    private final AuthController controller = new AuthController(authentication, mock(OtpRateLimiter.class),
            cookies, properties, new ClockSource(clock));

    @Test void otpVerificationSetsHostOnlyHttpOnlyRefreshCookieForAuthPath() {
        when(authentication.verifyOtp("employee@example.com", "123456")).thenReturn(result("first-refresh"));
        var response = controller.verifyOtp(new VerifyOtpRequest("employee@example.com", "123456"));
        String header = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertNotNull(header);
        assertTrue(header.startsWith("hrms_refresh_token=first-refresh;"));
        assertTrue(header.contains("Path=/api/v1/auth"));
        assertTrue(header.contains("Secure"));
        assertTrue(header.contains("HttpOnly"));
        assertTrue(header.contains("SameSite=None"));
        assertTrue(header.contains("Max-Age=2592000"));
        assertFalse(header.contains("Domain="));
        assertEquals("signed-access", response.getBody().data().accessToken());
    }

    @Test void refreshReadsConfiguredCookieNameAndRotatesCookieWithoutAccessBearer() {
        when(authentication.refresh("first-refresh")).thenReturn(result("rotated-refresh"));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        request.setCookies(new Cookie("other_cookie", "ignored"), new Cookie("hrms_refresh_token", "first-refresh"));

        var response = controller.refresh(request);

        verify(authentication).refresh("first-refresh");
        assertTrue(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE).startsWith("hrms_refresh_token=rotated-refresh;"));
        assertEquals("signed-access", response.getBody().data().accessToken());
    }

    @Test void absentCookieIsPassedToValidationRatherThanAuthenticationEntryPoint() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        when(authentication.refresh(null)).thenThrow(new ApiException(ErrorCode.INVALID_REFRESH_TOKEN,
                HttpStatus.UNAUTHORIZED, "The refresh token is invalid or expired"));
        ApiException error = assertThrows(ApiException.class, () -> controller.refresh(request));
        verify(authentication).refresh(null);
        assertEquals(ErrorCode.INVALID_REFRESH_TOKEN, error.getErrorCode());
    }

    private AuthenticationService.AuthResult result(String rawRefresh) {
        var user = new AuthenticatedUserResponse("employee-1", "employee@example.com", UserRole.EMPLOYEE,
                UserStatus.ACTIVE, "employee-1");
        var response = new AuthenticationResponse("signed-access", "Bearer", 900, user);
        return new AuthenticationService.AuthResult(response, rawRefresh, clock.instant().plus(Duration.ofDays(30)));
    }

    private static AuthProperties productionCookieProperties() {
        AuthProperties base = AuthTestProperties.create();
        return new AuthProperties(base.jwt(), base.otp(),
                new AuthProperties.Cookie("hrms_refresh_token", "/api/v1/auth", true, "None", ""),
                base.mail(), base.rateLimit(), base.bootstrap());
    }
}
