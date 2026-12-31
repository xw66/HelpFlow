package com.helpflow.user;

import com.helpflow.auth.Actor;
import com.helpflow.common.ApiException;
import com.helpflow.user.AccountMapper.Account;
import com.helpflow.user.AccountMapper.UserView;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

@Service
class UserService {
    private final AccountMapper accounts;
    private final PasswordEncoder passwords;

    UserService(AccountMapper accounts, PasswordEncoder passwords) {
        this.accounts = accounts;
        this.passwords = passwords;
    }

    UserPage list(Actor actor, int page, int size) {
        actor.require(Permission.USER_MANAGE);
        long tenantId = actor.tenantId();
        return new UserPage(accounts.users(tenantId, size, (long) (page - 1) * size),
                accounts.userCount(tenantId), page, size);
    }

    @Transactional
    UserView create(Actor actor, UserController.CreateUser request) {
        actor.require(Permission.USER_MANAGE);
        String hash = checkedHash(request.password());
        lockForManagement(actor);
        long tenantId = actor.tenantId();
        long userId = insert(tenantId, request.username(), request.displayName().strip(), hash, request.role());
        return UserView.from(accounts.byId(tenantId, userId));
    }

    @Transactional
    UserView update(Actor actor, long userId, UserController.UpdateUser request) {
        actor.require(Permission.USER_MANAGE);
        String newHash = request.password() == null ? null : checkedHash(request.password());
        lockForManagement(actor);
        long tenantId = actor.tenantId();
        Account user = accounts.byId(tenantId, userId);
        if (user == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "用户不存在");
        }
        if ((user.role() == Role.CUSTOMER) != (request.role() == Role.CUSTOMER)) {
            throw new ApiException(HttpStatus.CONFLICT, "客户和员工账号需要分别创建");
        }
        boolean losesAdmin = user.active() && user.role() == Role.TENANT_ADMIN
                && (!request.active() || request.role() != Role.TENANT_ADMIN);
        if (losesAdmin && accounts.activeAdminCount(tenantId) == 1) {
            throw new ApiException(HttpStatus.CONFLICT, "企业至少需要一位启用的管理员");
        }

        boolean revoke = newHash != null || request.active() != user.active() || request.role() != user.role();
        accounts.updateUser(tenantId, userId, request.displayName().strip(), request.active(),
                newHash == null ? user.passwordHash() : newHash, revoke ? 1 : 0);
        if (request.role() != user.role()) {
            accounts.updateMembership(tenantId, userId, accounts.roleId(tenantId, request.role()));
        }
        return UserView.from(accounts.byId(tenantId, userId));
    }

    List<RoleView> roles(Actor actor) {
        actor.require(Permission.USER_MANAGE);
        var permissionsByRole = new LinkedHashMap<Role, Set<Permission>>();
        accounts.roleGrants(actor.tenantId()).forEach(grant -> {
            var permissions = permissionsByRole.computeIfAbsent(grant.code(), role -> EnumSet.noneOf(Permission.class));
            if (grant.permissionCode() != null) {
                permissions.add(grant.permissionCode());
            }
        });
        return permissionsByRole.entrySet().stream()
                .map(entry -> new RoleView(entry.getKey(), entry.getValue(), entry.getKey().availablePermissions()))
                .toList();
    }

    @Transactional
    RoleView updateRole(Actor actor, Role role, Set<Permission> permissions) {
        lockForManagement(actor);
        if (role == Role.TENANT_ADMIN || !role.availablePermissions().containsAll(permissions)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "不能修改管理员权限或授予超出角色范围的权限");
        }
        long tenantId = actor.tenantId();
        long roleId = accounts.roleId(tenantId, role);
        accounts.clearGrants(tenantId, roleId);
        permissions.forEach(permission -> accounts.grant(tenantId, roleId, permission));
        return new RoleView(role, permissions, role.availablePermissions());
    }

    long insert(long tenantId, String username, String displayName, String hash, Role role) {
        try {
            accounts.insertUser(tenantId, username, displayName, hash);
        } catch (DuplicateKeyException duplicate) {
            throw new ApiException(HttpStatus.CONFLICT, "该企业内账号已存在");
        }
        long userId = accounts.userId(tenantId, username);
        accounts.insertMembership(tenantId, userId, accounts.roleId(tenantId, role));
        if (role == Role.CUSTOMER) {
            accounts.insertCustomer(tenantId, userId);
        }
        return userId;
    }

    String checkedHash(String password) {
        if (password.isBlank() || password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "密码至少需要 12 个字符，且不得超过 72 字节");
        }
        return passwords.encode(password);
    }

    private void lockForManagement(Actor actor) {
        actor.require(Permission.USER_MANAGE);
        // Serializes concurrent changes to the active administrator set.
        accounts.lockTenant(actor.tenantId());
        Account actingUser = accounts.byId(actor.tenantId(), actor.userId());
        if (actingUser == null || !actingUser.active() || actingUser.role() != Role.TENANT_ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "当前账号无权管理企业用户");
        }
    }

    record UserPage(List<UserView> items, long total, int page, int size) {}

    record RoleView(Role code, Set<Permission> permissions, Set<Permission> availablePermissions) {}
}
