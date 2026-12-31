CREATE TABLE ai_evaluation_record (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    model_mode VARCHAR(12) NOT NULL,
    dataset_version VARCHAR(80) NOT NULL,
    rag_cases INT NOT NULL,
    agent_cases INT NOT NULL,
    metrics JSON NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY ix_eval_tenant (tenant_id, id),
    CONSTRAINT fk_evaluation_by FOREIGN KEY (tenant_id, created_by) REFERENCES sys_user (tenant_id, id)
);
