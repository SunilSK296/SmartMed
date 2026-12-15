package com.smartmed.security;

/** SpEL expressions used in {@code @PreAuthorize} - one place defines the authorization matrix. */
public final class Roles {

    public static final String STAFF = "hasRole('PHARMACY_STAFF')";
    public static final String INVENTORY = "hasRole('INVENTORY_MANAGER')";
    public static final String PHARMACY_MGR = "hasRole('PHARMACY_MANAGER')";
    public static final String ANY = "isAuthenticated()";
    public static final String MANAGERS = "hasAnyRole('INVENTORY_MANAGER','PHARMACY_MANAGER')";

    private Roles() {
    }
}
