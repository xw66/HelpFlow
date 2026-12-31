package com.helpflow.user;

import java.util.Set;

import static com.helpflow.user.Permission.*;

public enum Role {
    TENANT_ADMIN(Set.of(Permission.values())),
    AGENT(Set.of(TICKET_USE, TICKET_OPERATE, APPROVAL_REVIEW, ANALYTICS_VIEW, AI_USE)),
    CUSTOMER(Set.of(TICKET_USE, AI_USE));

    private final Set<Permission> availablePermissions;

    Role(Set<Permission> availablePermissions) {
        this.availablePermissions = availablePermissions;
    }

    public Set<Permission> availablePermissions() {
        return availablePermissions;
    }
}
