package com.helpflow.auth;

import com.helpflow.common.ApiException;
import com.helpflow.user.Permission;
import com.helpflow.user.Role;
import org.springframework.http.HttpStatus;

import java.util.Set;

public record Actor(long tenantId, long userId, String tenantCode, String tenantName, String username,
                    String displayName, Role role, Set<Permission> permissions, String sessionId) {
    public void require(Permission permission) {
        if (!permissions.contains(permission)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "当前账号无权执行此操作");
        }
    }
}
