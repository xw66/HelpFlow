ALTER TABLE ai_message ADD COLUMN pending_action JSON NULL AFTER sources;

CREATE INDEX ix_ai_conversation_linked
    ON ai_conversation (tenant_id, user_id, linked_ticket_id, deleted_at, updated_at DESC, id DESC);
