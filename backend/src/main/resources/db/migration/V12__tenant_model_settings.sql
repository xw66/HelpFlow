CREATE TABLE tenant_model_settings (
    tenant_id BIGINT NOT NULL,
    provider VARCHAR(24) NOT NULL,
    base_url VARCHAR(500),
    chat_model VARCHAR(160),
    encrypted_key VARCHAR(1024),
    PRIMARY KEY (tenant_id),
    CONSTRAINT fk_model_settings_tenant FOREIGN KEY (tenant_id) REFERENCES sys_tenant (id),
    CONSTRAINT ck_model_settings_connection CHECK (
        (provider = 'MOCK' AND base_url IS NULL AND chat_model IS NULL AND encrypted_key IS NULL)
        OR (provider <> 'MOCK' AND base_url IS NOT NULL AND chat_model IS NOT NULL AND encrypted_key IS NOT NULL)
    )
);
