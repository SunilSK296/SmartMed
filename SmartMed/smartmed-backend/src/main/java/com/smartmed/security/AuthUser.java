package com.smartmed.security;

/** Authenticated principal carried in the Spring Security context. */
public record AuthUser(String id, String username, String fullName, Role role) {
}
