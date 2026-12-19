package com.smartmed.security;

/** The three human roles of SmartMed. Suppliers are external and have no login. */
public enum Role {
    PHARMACY_STAFF, INVENTORY_MANAGER, PHARMACY_MANAGER;

    public String authority() {
        return "ROLE_" + name();
    }
}
