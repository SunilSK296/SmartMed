package com.smartmed.security;

import static org.junit.jupiter.api.Assertions.*;

import com.smartmed.config.AppProperties;
import com.smartmed.support.TestProps;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private final JwtService jwt = new JwtService(TestProps.props());
    private final AuthUser user = new AuthUser("u1", "inventory", "Ravi", Role.INVENTORY_MANAGER);

    @Test void issuedTokenRoundTripsWithRoleAndUniqueId() {
        JwtService.Issued a = jwt.issue(user);
        JwtService.Issued b = jwt.issue(user);
        JwtService.Parsed p = jwt.parse(a.token()).orElseThrow();
        assertEquals("u1", p.user().id());
        assertEquals("inventory", p.user().username());
        assertEquals(Role.INVENTORY_MANAGER, p.user().role());
        assertNotEquals(p.jti(), jwt.parse(b.token()).orElseThrow().jti(), "jti must be unique so logout can revoke one token");
    }

    @Test void tamperedAndGarbageTokensAreRejected() {
        String token = jwt.issue(user).token();
        String tampered = token.substring(0, token.length() - 3) + (token.endsWith("abc") ? "xyz" : "abc");
        assertTrue(jwt.parse(tampered).isEmpty());
        assertTrue(jwt.parse("not-a-jwt").isEmpty());
        assertTrue(jwt.parse("").isEmpty());
    }

    @Test void tokenSignedWithAnotherKeyIsRejected() {
        AppProperties base = TestProps.props();
        AppProperties other = new AppProperties(
                new AppProperties.Jwt("a-completely-different-secret-key-32-chars!!", Duration.ofHours(1)), base.cors(),
                base.departments(), base.engine(), base.database(), base.priority(), base.restock(), base.monitor(),
                base.notifications(), base.metrics(), base.seed(), base.demo());
        String foreign = new JwtService(other).issue(user).token();
        assertTrue(jwt.parse(foreign).isEmpty());
    }

    @Test void expiredTokenIsRejected() {
        AppProperties base = TestProps.props();
        AppProperties shortLived = new AppProperties(new AppProperties.Jwt(base.jwt().secret(), Duration.ofSeconds(-5)),
                base.cors(), base.departments(), base.engine(), base.database(), base.priority(), base.restock(),
                base.monitor(), base.notifications(), base.metrics(), base.seed(), base.demo());
        assertTrue(jwt.parse(new JwtService(shortLived).issue(user).token()).isEmpty());
    }

    @Test void weakSecretIsRefusedAtStartup() {
        AppProperties base = TestProps.props();
        AppProperties weak = new AppProperties(new AppProperties.Jwt("short", Duration.ofHours(1)), base.cors(),
                base.departments(), base.engine(), base.database(), base.priority(), base.restock(), base.monitor(),
                base.notifications(), base.metrics(), base.seed(), base.demo());
        assertThrows(IllegalStateException.class, () -> new JwtService(weak));
    }
}
