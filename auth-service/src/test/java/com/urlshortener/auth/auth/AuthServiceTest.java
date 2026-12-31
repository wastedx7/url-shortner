package com.urlshortener.auth.auth;

import com.urlshortener.auth.auth.dto.AuthResponse;
import com.urlshortener.auth.auth.dto.LoginRequest;
import com.urlshortener.auth.auth.dto.RefreshRequest;
import com.urlshortener.auth.auth.dto.RegisterRequest;
import com.urlshortener.auth.common.ApiException;
import com.urlshortener.auth.security.JwtProperties;
import com.urlshortener.auth.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");

    @Mock
    private UserRepository userRepository;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder(4);
        JwtProperties props = new JwtProperties(
                "unit-test-jwt-secret-key-at-least-32-bytes-long",
                "url-shortener-auth",
                Duration.ofMinutes(15),
                Duration.ofDays(7)
        );
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        jwtService = new JwtService(props, clock);
        authService = new AuthService(userRepository, passwordEncoder, jwtService, clock);
    }

    @Test
    void registersUserWithNormalizedEmailAndBcryptHash() {
        when(userRepository.existsByEmail("alice@example.com")).thenReturn(false);
        when(userRepository.save(any(UserEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        AuthResponse response = authService.register(new RegisterRequest("  Alice@Example.com ", "StrongPass1!"));

        assertThat(response.email()).isEqualTo("alice@example.com");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(900L);
        assertThat(response.accessToken()).isNotBlank();
        assertThat(response.refreshToken()).isNotBlank();
    }

    @Test
    void rejectsDuplicateEmailWith409() {
        when(userRepository.existsByEmail("taken@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(new RegisterRequest("taken@example.com", "StrongPass1!")))
                .isInstanceOf(ApiException.class)
                .extracting("status")
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void loginVerifiesPasswordAndRejectsWrongPassword() {
        UserEntity user = new UserEntity(
                UUID.randomUUID(),
                "bob@example.com",
                passwordEncoder.encode("CorrectHorse99"),
                NOW
        );
        when(userRepository.findByEmail("bob@example.com")).thenReturn(Optional.of(user));

        AuthResponse ok = authService.login(new LoginRequest("bob@example.com", "CorrectHorse99"));
        assertThat(ok.userId()).isEqualTo(user.getId());

        assertThatThrownBy(() -> authService.login(new LoginRequest("bob@example.com", "WrongPassword")))
                .isInstanceOf(ApiException.class)
                .extracting("status")
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void refreshRejectsAccessTokenAndAcceptsRefreshToken() {
        UserEntity user = new UserEntity(UUID.randomUUID(), "eve@example.com", "hash", NOW);
        String accessToken = jwtService.issueAccessToken(user.getId(), user.getEmail());
        String refreshToken = jwtService.issueRefreshToken(user.getId(), user.getEmail());
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.refresh(new RefreshRequest(accessToken)))
                .isInstanceOf(ApiException.class)
                .extracting("status")
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        AuthResponse refreshed = authService.refresh(new RefreshRequest(refreshToken));
        assertThat(refreshed.userId()).isEqualTo(user.getId());
        assertThat(refreshed.accessToken()).isNotBlank();
    }
}
