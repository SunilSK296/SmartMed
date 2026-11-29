package com.smartmed.auth;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartmed.audit.AuditService;
import com.smartmed.common.ApiException;
import com.smartmed.engine.database.repository.UserRepository;
import com.smartmed.security.JwtService;
import com.smartmed.security.RevokedToken;
import com.smartmed.security.Role;
import com.smartmed.support.TestProps;
import com.smartmed.users.User;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class AuthServiceTest {

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private UserRepository users;
    private MongoTemplate mongo;
    private AuditService audit;
    private JwtService jwt;
    private AuthService auth;

    @BeforeEach void setUp() {
        users = mock(UserRepository.class);
        mongo = mock(MongoTemplate.class);
        audit = mock(AuditService.class);
        jwt = new JwtService(TestProps.props());
        auth = new AuthService(users, encoder, jwt, mongo, audit, new LoginAttemptTracker());
        User u = new User();
        u.id = "u1";
        u.username = "staff";
        u.fullName = "Asha";
        u.role = Role.PHARMACY_STAFF;
        u.passwordHash = encoder.encode("Staff@12345");
        when(users.findByUsername("staff")).thenReturn(Optional.of(u));
    }

    @Test void loginIssuesATokenCarryingTheRole() {
        AuthService.LoginResult r = auth.login("staff", "Staff@12345");
        assertEquals(Role.PHARMACY_STAFF, jwt.parse(r.token()).orElseThrow().user().role());
        verify(audit).logAs(eq("u1"), eq("staff"), eq("SECURITY"), eq("LOGIN"), anyString(), anyString(), any(), any(), any());
    }

    @Test void wrongPasswordAndUnknownUserGetTheSameGenericError() {
        ApiException a = assertThrows(ApiException.class, () -> auth.login("staff", "wrong"));
        ApiException b = assertThrows(ApiException.class, () -> auth.login("nobody", "whatever"));
        assertEquals(HttpStatus.UNAUTHORIZED, a.getStatus());
        assertEquals(a.getMessage(), b.getMessage(), "must not reveal whether the user exists");
    }

    @Test void inactiveUserCannotLogIn() {
        User u = users.findByUsername("staff").orElseThrow();
        u.active = false;
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ApiException.class, () -> auth.login("staff", "Staff@12345")).getStatus());
    }

    @Test void accountLocksAfterFiveFailuresEvenForTheCorrectPassword() {
        for (int i = 0; i < 5; i++) {
            assertThrows(ApiException.class, () -> auth.login("staff", "bad"));
        }
        ApiException locked = assertThrows(ApiException.class, () -> auth.login("staff", "Staff@12345"));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, locked.getStatus());
        assertEquals("ACCOUNT_LOCKED", locked.getCode());
    }

    @Test void successfulLoginResetsTheFailureCounter() {
        for (int i = 0; i < 4; i++) {
            assertThrows(ApiException.class, () -> auth.login("staff", "bad"));
        }
        assertNotNull(auth.login("staff", "Staff@12345"));
        for (int i = 0; i < 4; i++) {
            assertThrows(ApiException.class, () -> auth.login("staff", "bad"));
        }
        assertNotNull(auth.login("staff", "Staff@12345"), "counter was reset by the successful login");
    }

    @Test void logoutRevokesTheTokenId() {
        String token = auth.login("staff", "Staff@12345").token();
        auth.logout(token);
        verify(mongo).save(any(RevokedToken.class));
        auth.logout(null);
        auth.logout("garbage");
        verify(mongo, never()).save(eq("garbage"));
    }
}
