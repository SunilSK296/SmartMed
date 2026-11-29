package com.smartmed.security;

import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** Static access to the current principal (empty for scheduled/system work). */
public final class CurrentUser {

    public static final AuthUser SYSTEM = new AuthUser("system", "system", "SmartMed System", Role.INVENTORY_MANAGER);

    private CurrentUser() {
    }

    public static Optional<AuthUser> get() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a != null && a.getPrincipal() instanceof AuthUser u) {
            return Optional.of(u);
        }
        return Optional.empty();
    }

    public static AuthUser require() {
        return get().orElseThrow(() -> new org.springframework.security.authentication
                .AuthenticationCredentialsNotFoundException("Not authenticated"));
    }

    public static AuthUser orSystem() {
        return get().orElse(SYSTEM);
    }
}
