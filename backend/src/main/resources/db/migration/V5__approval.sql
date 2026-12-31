ALTER TABLE ticket
    ADD COLUMN taken_over_by BIGINT,
    ADD COLUMN taken_over_at TIMESTAMP(6),
    ADD CONSTRAINT fk_ticket_takeover_owner FOREIGN KEY (tenant_id, taken_over_by) REFERENCES sys_user (tenant_id, id);

CREATE TABLE ticket_approval (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    ticket_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    requester_id BIGINT NOT NULL,
    reviewer_id BIGINT,
    action VARCHAR(24) NOT NULL,
    amount_cents BIGINT NOT NULL,
    reason VARCHAR(600) NOT NULL,
    state VARCHAR(16) NOT NULL,
    opinion VARCHAR(600),
    execution_result VARCHAR(400),
    created_at TIMESTAMP(6) NOT NULL,
    reviewed_at TIMESTAMP(6),
    executed_at TIMESTAMP(6),
    pending_ticket BIGINT GENERATED ALWAYS AS (IF(state = 'PENDING', ticket_id, NULL)) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uk_approval_tenant_id (tenant_id, id),
    UNIQUE KEY uk_approval_pending (tenant_id, pending_ticket),
    KEY ix_approval_state (tenant_id, state, id),
    KEY ix_approval_ticket (tenant_id, ticket_id, id),
    CONSTRAINT fk_approval_ticket FOREIGN KEY (tenant_id, ticket_id) REFERENCES ticket (tenant_id, id),
    CONSTRAINT fk_approval_order FOREIGN KEY (tenant_id, order_id) REFERENCES orders (tenant_id, id),
    CONSTRAINT fk_approval_requester FOREIGN KEY (tenant_id, requester_id) REFERENCES sys_user (tenant_id, id),
    CONSTRAINT fk_approval_reviewer FOREIGN KEY (tenant_id, reviewer_id) REFERENCES sys_user (tenant_id, id),
    CONSTRAINT ck_approval_amount CHECK (amount_cents >= 0),
    CONSTRAINT ck_approval_state CHECK (state IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT ck_approval_action CHECK (action IN ('REFUND', 'COMPENSATION', 'CANCEL_ORDER'))
);

CREATE TABLE order_action_simulation (
    tenant_id BIGINT NOT NULL,
    approval_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    action VARCHAR(24) NOT NULL,
    amount_cents BIGINT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (tenant_id, approval_id),
    KEY ix_simulated_order (tenant_id, order_id),
    CONSTRAINT fk_simulation_approval FOREIGN KEY (tenant_id, approval_id) REFERENCES ticket_approval (tenant_id, id),
    CONSTRAINT fk_simulation_order FOREIGN KEY (tenant_id, order_id) REFERENCES orders (tenant_id, id)
);
