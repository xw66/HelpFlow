ALTER TABLE ticket
    ADD COLUMN order_id BIGINT NULL,
    ADD KEY ix_ticket_order (tenant_id, order_id),
    ADD KEY ix_ticket_created (tenant_id, created_at),
    ADD CONSTRAINT fk_ticket_order FOREIGN KEY (tenant_id, order_id) REFERENCES orders (tenant_id, id);

ALTER TABLE ticket_comment
    ADD UNIQUE KEY uk_comment_ticket (tenant_id, ticket_id, id);

CREATE TABLE ticket_attachment (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    ticket_id BIGINT NOT NULL,
    comment_id BIGINT NULL,
    name VARCHAR(180) NOT NULL,
    media_type VARCHAR(32) NOT NULL,
    size_bytes INT NOT NULL,
    content MEDIUMBLOB NOT NULL,
    PRIMARY KEY (id),
    KEY ix_attachment_ticket (tenant_id, ticket_id, comment_id, id),
    CONSTRAINT fk_attachment_ticket FOREIGN KEY (tenant_id, ticket_id) REFERENCES ticket (tenant_id, id),
    CONSTRAINT fk_attachment_comment FOREIGN KEY (tenant_id, ticket_id, comment_id)
        REFERENCES ticket_comment (tenant_id, ticket_id, id),
    CONSTRAINT ck_attachment_size CHECK (size_bytes BETWEEN 1 AND 2097152 AND size_bytes = OCTET_LENGTH(content))
);

CREATE TABLE ticket_rating (
    tenant_id BIGINT NOT NULL,
    ticket_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    stars TINYINT NOT NULL,
    feedback VARCHAR(500) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (tenant_id, ticket_id),
    KEY ix_rating_created (tenant_id, created_at),
    CONSTRAINT fk_rating_ticket FOREIGN KEY (tenant_id, ticket_id) REFERENCES ticket (tenant_id, id),
    CONSTRAINT fk_rating_author FOREIGN KEY (tenant_id, author_id) REFERENCES sys_user (tenant_id, id),
    CONSTRAINT ck_rating_stars CHECK (stars BETWEEN 1 AND 5)
);

CREATE INDEX ix_ai_message_analytics ON ai_message (tenant_id, model_mode, role, created_at);
