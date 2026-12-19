package com.smartmed.security;

public record AuthUser(String id, String username, String fullName, Role role) {
}
