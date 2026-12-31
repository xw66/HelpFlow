package com.helpflow.user;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Delete;

import java.util.List;

@Mapper
public interface AccountMapper {
    String ACCOUNT_COLUMNS = """
            SELECT u.id, u.tenant_id, u.username, u.display_name, u.password_hash,
                   u.active, u.auth_version, r.code AS role, r.id AS role_id,
                   t.code AS tenant_code, t.display_name AS tenant_name
              FROM sys_user u
              JOIN sys_tenant t ON t.id = u.tenant_id
              JOIN sys_user_role ur ON ur.tenant_id = u.tenant_id AND ur.user_id = u.id
              JOIN sys_role r ON r.tenant_id = ur.tenant_id AND r.id = ur.role_id
            """;

    @Select(ACCOUNT_COLUMNS + " WHERE t.code = #{tenantCode} AND u.username = #{username}")
    Account byLogin(String tenantCode, String username);

    @Select(ACCOUNT_COLUMNS + " WHERE u.tenant_id = #{tenantId} AND u.id = #{userId}")
    Account byId(long tenantId, long userId);

    @Select("""
            SELECT u.id, u.username, u.display_name, u.active, r.code AS role
              FROM sys_user u
              JOIN sys_user_role ur ON ur.tenant_id = u.tenant_id AND ur.user_id = u.id
              JOIN sys_role r ON r.tenant_id = ur.tenant_id AND r.id = ur.role_id
             WHERE u.tenant_id = #{tenantId}
             ORDER BY u.id
             LIMIT #{limit} OFFSET #{offset}
            """)
    List<UserView> users(long tenantId, int limit, long offset);

    @Select("SELECT COUNT(*) FROM sys_user WHERE tenant_id = #{tenantId}")
    long userCount(long tenantId);

    @Select("""
            SELECT COUNT(*) FROM sys_user u
              JOIN sys_user_role ur ON ur.tenant_id = u.tenant_id AND ur.user_id = u.id
              JOIN sys_role r ON r.tenant_id = ur.tenant_id AND r.id = ur.role_id
             WHERE u.tenant_id = #{tenantId} AND u.active = TRUE AND r.code = 'TENANT_ADMIN'
            """)
    int activeAdminCount(long tenantId);

    @Select("SELECT id FROM sys_tenant WHERE id = #{tenantId} FOR UPDATE")
    long lockTenant(long tenantId);

    @Select("SELECT id FROM sys_tenant WHERE code = #{code} FOR UPDATE")
    long lockTenantByCode(String code);

    @Select("""
            SELECT permission_code FROM sys_role_permission
             WHERE tenant_id = #{tenantId} AND role_id = #{roleId}
            """)
    List<Permission> permissions(long tenantId, long roleId);

    @Select("""
            SELECT r.code, rp.permission_code FROM sys_role r
              LEFT JOIN sys_role_permission rp ON rp.tenant_id = r.tenant_id AND rp.role_id = r.id
             WHERE r.tenant_id = #{tenantId} ORDER BY r.id, rp.permission_code
            """)
    List<RoleGrant> roleGrants(long tenantId);

    @Select("SELECT id FROM sys_role WHERE tenant_id = #{tenantId} AND code = #{role}")
    long roleId(long tenantId, Role role);

    @Insert("""
            INSERT INTO sys_tenant (code, display_name) VALUES (#{code}, #{displayName})
            ON DUPLICATE KEY UPDATE id = id
            """)
    void ensureTenant(String code, String displayName);

    @Insert("INSERT INTO sys_role (tenant_id, code) VALUES (#{tenantId}, #{role})")
    void insertRole(long tenantId, Role role);

    @Insert("""
            INSERT INTO sys_role_permission (tenant_id, role_id, permission_code)
            VALUES (#{tenantId}, #{roleId}, #{permission})
            """)
    void grant(long tenantId, long roleId, Permission permission);

    @Delete("DELETE FROM sys_role_permission WHERE tenant_id = #{tenantId} AND role_id = #{roleId}")
    void clearGrants(long tenantId, long roleId);

    @Insert("""
            INSERT INTO sys_user (tenant_id, username, display_name, password_hash)
            VALUES (#{tenantId}, #{username}, #{displayName}, #{passwordHash})
            """)
    void insertUser(long tenantId, String username, String displayName, String passwordHash);

    @Select("SELECT id FROM sys_user WHERE tenant_id = #{tenantId} AND username = #{username}")
    long userId(long tenantId, String username);

    @Insert("""
            INSERT INTO sys_user_role (tenant_id, user_id, role_id)
            VALUES (#{tenantId}, #{userId}, #{roleId})
            """)
    void insertMembership(long tenantId, long userId, long roleId);

    @Update("UPDATE sys_user_role SET role_id = #{roleId} WHERE tenant_id = #{tenantId} AND user_id = #{userId}")
    void updateMembership(long tenantId, long userId, long roleId);

    @Insert("INSERT INTO customer (tenant_id, user_id) VALUES (#{tenantId}, #{userId})")
    void insertCustomer(long tenantId, long userId);

    @Update("""
            UPDATE sys_user
               SET display_name = #{displayName}, active = #{active},
                   password_hash = #{passwordHash}, auth_version = auth_version + #{revoke}
             WHERE tenant_id = #{tenantId} AND id = #{userId}
            """)
    void updateUser(long tenantId, long userId, String displayName, boolean active, String passwordHash, int revoke);

    record Account(long id, long tenantId, String username, String displayName, String passwordHash,
                   boolean active, int authVersion, Role role, long roleId, String tenantCode, String tenantName) {}

    record UserView(long id, String username, String displayName, boolean active, Role role) {
        static UserView from(Account account) {
            return new UserView(account.id(), account.username(), account.displayName(), account.active(), account.role());
        }
    }

    record RoleGrant(Role code, Permission permissionCode) {}
}
