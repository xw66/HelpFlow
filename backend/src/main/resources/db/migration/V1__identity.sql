CREATE TABLE sys_tenant (
    id BIGINT NOT NULL AUTO_INCREMENT,
    code VARCHAR(40) NOT NULL,
    display_name VARCHAR(100) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_code (code)
);

CREATE TABLE sys_user (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    username VARCHAR(40) NOT NULL,
    display_name VARCHAR(80) NOT NULL,
    password_hash VARCHAR(60) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    auth_version INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_tenant_id (tenant_id, id),
    UNIQUE KEY uk_user_tenant_username (tenant_id, username),
    CONSTRAINT fk_user_tenant FOREIGN KEY (tenant_id) REFERENCES sys_tenant (id)
);

CREATE TABLE sys_role (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    code VARCHAR(32) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_role_tenant_id (tenant_id, id),
    UNIQUE KEY uk_role_tenant_code (tenant_id, code),
    CONSTRAINT fk_role_tenant FOREIGN KEY (tenant_id) REFERENCES sys_tenant (id)
);

CREATE TABLE sys_permission (
    code VARCHAR(32) NOT NULL,
    PRIMARY KEY (code)
);

CREATE TABLE sys_user_role (
    tenant_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    PRIMARY KEY (tenant_id, user_id),
    KEY ix_membership_role (tenant_id, role_id, user_id),
    CONSTRAINT fk_membership_user FOREIGN KEY (tenant_id, user_id) REFERENCES sys_user (tenant_id, id),
    CONSTRAINT fk_membership_role FOREIGN KEY (tenant_id, role_id) REFERENCES sys_role (tenant_id, id)
);

CREATE TABLE sys_role_permission (
    tenant_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    permission_code VARCHAR(32) NOT NULL,
    PRIMARY KEY (tenant_id, role_id, permission_code),
    CONSTRAINT fk_grant_role FOREIGN KEY (tenant_id, role_id) REFERENCES sys_role (tenant_id, id),
    CONSTRAINT fk_grant_permission FOREIGN KEY (permission_code) REFERENCES sys_permission (code)
);

CREATE TABLE customer (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_customer_tenant_id (tenant_id, id),
    UNIQUE KEY uk_customer_user (tenant_id, user_id),
    CONSTRAINT fk_customer_user FOREIGN KEY (tenant_id, user_id) REFERENCES sys_user (tenant_id, id)
);

INSERT INTO sys_permission (code) VALUES
    ('USER_MANAGE'), ('TICKET_USE'), ('TICKET_OPERATE'), ('KNOWLEDGE_MANAGE'),
    ('APPROVAL_REVIEW'), ('ANALYTICS_VIEW'), ('AI_USE');
