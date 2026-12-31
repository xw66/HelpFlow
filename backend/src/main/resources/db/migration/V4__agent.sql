CREATE TABLE orders (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    order_number VARCHAR(40) NOT NULL,
    item VARCHAR(120) NOT NULL,
    amount_cents BIGINT NOT NULL,
    status VARCHAR(24) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_tenant_id (tenant_id, id),
    UNIQUE KEY uk_order_number (tenant_id, order_number),
    KEY ix_order_customer (tenant_id, customer_id, id),
    CONSTRAINT fk_order_customer FOREIGN KEY (tenant_id, customer_id) REFERENCES customer (tenant_id, id),
    CONSTRAINT ck_order_status CHECK (status IN ('PAID', 'SHIPPED', 'DELIVERED', 'REFUNDED', 'CANCELLED')),
    CONSTRAINT ck_order_amount CHECK (amount_cents >= 0)
);

CREATE TABLE logistics (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    carrier VARCHAR(80),
    tracking_number VARCHAR(50),
    status VARCHAR(24) NOT NULL,
    description VARCHAR(240) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_logistics_order (tenant_id, order_id),
    CONSTRAINT fk_logistics_order FOREIGN KEY (tenant_id, order_id) REFERENCES orders (tenant_id, id)
);

CREATE TABLE refund_policy (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    code VARCHAR(32) NOT NULL,
    title VARCHAR(120) NOT NULL,
    return_window_days INT NOT NULL,
    terms VARCHAR(600) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_policy_code (tenant_id, code),
    CONSTRAINT fk_policy_tenant FOREIGN KEY (tenant_id) REFERENCES sys_tenant (id)
);

CREATE TABLE ai_tool_call_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    run_id CHAR(36) NOT NULL,
    sequence_number INT NOT NULL,
    tool_name VARCHAR(64) NOT NULL,
    arguments JSON NOT NULL,
    status VARCHAR(24) NOT NULL,
    result_summary JSON NOT NULL,
    duration_ms BIGINT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tool_run_sequence (tenant_id, user_id, run_id, sequence_number),
    CONSTRAINT fk_tool_log_user FOREIGN KEY (tenant_id, user_id) REFERENCES sys_user (tenant_id, id)
);
