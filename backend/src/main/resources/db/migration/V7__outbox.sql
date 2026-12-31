CREATE TABLE outbox_event (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    kind VARCHAR(32) NOT NULL,
    entity_id BIGINT NOT NULL,
    payload JSON NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    available_at TIMESTAMP(6) NOT NULL,
    published_at TIMESTAMP(6),
    handled_at TIMESTAMP(6),
    attempts INT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY ix_outbox_publish (handled_at, available_at, published_at, id),
    CONSTRAINT fk_outbox_tenant FOREIGN KEY (tenant_id) REFERENCES sys_tenant (id)
);

INSERT INTO outbox_event (tenant_id, kind, entity_id, payload, created_at, available_at)
SELECT v.tenant_id, 'DOCUMENT_INDEX', v.id, JSON_OBJECT(), UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
  FROM knowledge_document_version v
  JOIN knowledge_document d ON d.tenant_id = v.tenant_id AND d.id = v.document_id AND d.latest_revision = v.revision
 WHERE d.deleted_at IS NULL AND v.status IN ('PENDING', 'PROCESSING');
