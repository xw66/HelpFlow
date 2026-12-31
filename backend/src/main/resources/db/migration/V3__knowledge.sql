CREATE TABLE knowledge_document (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    visibility VARCHAR(12) NOT NULL,
    latest_revision INT NOT NULL,
    published_revision INT,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    deleted_at TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_tenant_id (tenant_id, id),
    KEY ix_doc_tenant_listing (tenant_id, deleted_at, id),
    CONSTRAINT fk_doc_creator FOREIGN KEY (tenant_id, created_by) REFERENCES sys_user (tenant_id, id),
    CONSTRAINT ck_doc_visibility CHECK (visibility IN ('STAFF', 'CUSTOMER'))
);

CREATE TABLE knowledge_document_version (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    document_id BIGINT NOT NULL,
    revision INT NOT NULL,
    name VARCHAR(200) NOT NULL,
    content MEDIUMBLOB NOT NULL,
    status VARCHAR(16) NOT NULL,
    chunk_count INT NOT NULL DEFAULT 0,
    embedding_profile VARCHAR(64),
    error_message VARCHAR(200),
    processing_token CHAR(36),
    processing_started_at TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_version (tenant_id, document_id, revision),
    UNIQUE KEY uk_doc_version_tenant_id (tenant_id, id),
    KEY ix_doc_version_work (status, id),
    CONSTRAINT fk_version_document FOREIGN KEY (tenant_id, document_id) REFERENCES knowledge_document (tenant_id, id),
    CONSTRAINT ck_version_status CHECK (status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED'))
);

CREATE TABLE knowledge_chunk (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    version_id BIGINT NOT NULL,
    ordinal INT NOT NULL,
    location VARCHAR(200) NOT NULL,
    content TEXT NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_chunk_position (tenant_id, version_id, ordinal),
    CONSTRAINT fk_chunk_version FOREIGN KEY (tenant_id, version_id) REFERENCES knowledge_document_version (tenant_id, id)
);
