CREATE TABLE ticket_ai_advice (
    tenant_id BIGINT NOT NULL,
    ticket_id BIGINT NOT NULL,
    model_mode VARCHAR(12) NOT NULL,
    status VARCHAR(16) NOT NULL,
    category VARCHAR(32),
    summary VARCHAR(500),
    recommended_priority VARCHAR(2),
    department VARCHAR(40),
    assignee_id BIGINT,
    fields JSON,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (tenant_id, ticket_id),
    KEY ix_advice_metrics (tenant_id, model_mode, status),
    CONSTRAINT fk_advice_ticket FOREIGN KEY (tenant_id, ticket_id) REFERENCES ticket (tenant_id, id),
    CONSTRAINT fk_advice_assignee FOREIGN KEY (tenant_id, assignee_id) REFERENCES sys_user (tenant_id, id)
);
