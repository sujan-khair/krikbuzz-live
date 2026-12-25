package com.krikbuzz.model;

public enum Role {
    FAN,
    ADMIN;

    public String asLower() {
        return name().toLowerCase();
    }
}
