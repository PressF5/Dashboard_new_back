--liquibase formatted sql
--changeset dashboard:013-import-batch-ownership

ALTER TABLE import_batch
    ADD COLUMN uploaded_by BIGINT,
    ADD COLUMN import_type VARCHAR(30);

ALTER TABLE import_batch
    ADD CONSTRAINT fk_import_batch_uploaded_by
    FOREIGN KEY (uploaded_by) REFERENCES admin_user(id) ON DELETE SET NULL;

-- Классифицируем старые записи по тексту сообщения, но не назначаем им владельца:
-- достоверно восстановить автора старых загрузок невозможно.
UPDATE import_batch
SET import_type = CASE
    WHEN lower(coalesce(message, '')) LIKE '%публикац%' THEN 'PUBLICATIONS'
    ELSE 'STATISTICS'
END
WHERE import_type IS NULL;

CREATE INDEX idx_import_batch_owner_type_uploaded
    ON import_batch(uploaded_by, import_type, uploaded_at DESC);
