CREATE TABLE ticket (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    assignee_id BIGINT,
    subject VARCHAR(160) NOT NULL,
    description TEXT NOT NULL,
    priority VARCHAR(2) NOT NULL,
    status VARCHAR(24) NOT NULL,
    request_key CHAR(36) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    sla_due_at TIMESTAMP(6) NOT NULL,
    sla_reminded_at TIMESTAMP(6),
    resolved_at TIMESTAMP(6),
    closed_at TIMESTAMP(6),
    archived_at TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_ticket_tenant_id (tenant_id, id),
    UNIQUE KEY uk_ticket_request (tenant_id, created_by, request_key),
    KEY ix_ticket_listing (tenant_id, archived_at, id),
    KEY ix_ticket_customer (tenant_id, customer_id, archived_at, id),
    KEY ix_ticket_status (tenant_id, status, archived_at, id),
    KEY ix_ticket_assignee (tenant_id, assignee_id, archived_at, status),
    KEY ix_ticket_sla (sla_reminded_at, sla_due_at),
    CONSTRAINT fk_ticket_customer FOREIGN KEY (tenant_id, customer_id) REFERENCES customer (tenant_id, id),
    CONSTRAINT fk_ticket_creator FOREIGN KEY (tenant_id, created_by) REFERENCES sys_user (tenant_id, id),
    CONSTRAINT fk_ticket_assignee FOREIGN KEY (tenant_id, assignee_id) REFERENCES sys_user (tenant_id, id),
    CONSTRAINT ck_ticket_priority CHECK (priority IN ('P1', 'P2', 'P3', 'P4')),
    CONSTRAINT ck_ticket_status CHECK (status IN
        ('NEW', 'ASSIGNED', 'IN_PROGRESS', 'WAITING_CUSTOMER', 'PENDING_APPROVAL', 'RESOLVED', 'CLOSED'))
);

CREATE TABLE ticket_comment (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    ticket_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    content TEXT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    KEY ix_comment_ticket (tenant_id, ticket_id, id),
    CONSTRAINT fk_comment_ticket FOREIGN KEY (tenant_id, ticket_id) REFERENCES ticket (tenant_id, id),
    CONSTRAINT fk_comment_author FOREIGN KEY (tenant_id, author_id) REFERENCES sys_user (tenant_id, id)
);

CREATE TABLE ticket_operation_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    ticket_id BIGINT NOT NULL,
    actor_id BIGINT,
    operation VARCHAR(32) NOT NULL,
    from_status VARCHAR(24),
    to_status VARCHAR(24) NOT NULL,
    detail VARCHAR(240) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    KEY ix_operation_ticket (tenant_id, ticket_id, id),
    CONSTRAINT fk_operation_ticket FOREIGN KEY (tenant_id, ticket_id) REFERENCES ticket (tenant_id, id),
    CONSTRAINT fk_operation_actor FOREIGN KEY (tenant_id, actor_id) REFERENCES sys_user (tenant_id, id)
);

CREATE TABLE ticket_assignment (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    ticket_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    previous_assignee_id BIGINT,
    assignee_id BIGINT NOT NULL,
    automatic BOOLEAN NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    KEY ix_assignment_ticket (tenant_id, ticket_id, id),
    CONSTRAINT fk_assignment_ticket FOREIGN KEY (tenant_id, ticket_id) REFERENCES ticket (tenant_id, id),
    CONSTRAINT fk_assignment_actor FOREIGN KEY (tenant_id, actor_id) REFERENCES sys_user (tenant_id, id),
    CONSTRAINT fk_assignment_previous FOREIGN KEY (tenant_id, previous_assignee_id) REFERENCES sys_user (tenant_id, id),
    CONSTRAINT fk_assignment_assignee FOREIGN KEY (tenant_id, assignee_id) REFERENCES sys_user (tenant_id, id)
);

CREATE TABLE notification_record (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    ticket_id BIGINT,
    kind VARCHAR(32) NOT NULL,
    content VARCHAR(300) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    read_at TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY ix_notification_inbox (tenant_id, user_id, read_at, id),
    CONSTRAINT fk_notification_user FOREIGN KEY (tenant_id, user_id) REFERENCES sys_user (tenant_id, id),
    CONSTRAINT fk_notification_ticket FOREIGN KEY (tenant_id, ticket_id) REFERENCES ticket (tenant_id, id)
);
