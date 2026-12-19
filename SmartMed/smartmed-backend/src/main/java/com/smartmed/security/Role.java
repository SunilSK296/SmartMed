package com.smartmed.security;

public enum Role {
    PHARMACY_STAFF, INVENTORY_MANAGER, PHARMACY_MANAGER;

    public String authority() {
        return "ROLE_" + name();
    }
}
