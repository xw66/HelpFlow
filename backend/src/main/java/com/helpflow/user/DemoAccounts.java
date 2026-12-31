package com.helpflow.user;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.core.annotation.Order;

@Component
@Order(10)
class DemoAccounts implements ApplicationRunner {
    private final AccountMapper accounts;
    private final UserService users;
    private final String password;

    DemoAccounts(AccountMapper accounts, UserService users, @Value("${helpflow.auth.demo-password}") String password) {
        this.accounts = accounts;
        this.users = users;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (password.isBlank()) {
            return;
        }
        seed("alpha", "星澜零售");
        seed("beta", "北辰软件");
    }

    private void seed(String code, String name) {
        accounts.ensureTenant(code, name);
        long tenantId = accounts.lockTenantByCode(code);
        if (accounts.userCount(tenantId) > 0) {
            return;
        }
        for (Role role : Role.values()) {
            accounts.insertRole(tenantId, role);
            long roleId = accounts.roleId(tenantId, role);
            role.availablePermissions().forEach(permission -> accounts.grant(tenantId, roleId, permission));
        }
        users.insert(tenantId, "admin", "企业管理员", users.checkedHash(password), Role.TENANT_ADMIN);
        users.insert(tenantId, "agent", "客户支持", users.checkedHash(password), Role.AGENT);
        users.insert(tenantId, "customer", "体验客户", users.checkedHash(password), Role.CUSTOMER);
    }
}
