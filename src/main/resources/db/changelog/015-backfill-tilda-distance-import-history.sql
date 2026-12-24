--liquibase formatted sql
--changeset dashboard:015-backfill-tilda-distance-import-history

-- Сохраняем в общей истории уже существующие успешные загрузки.
-- Источник истины для владельца — автор соответствующего снимка.
INSERT INTO import_batch (
    uploaded_at,
    snapshot_date,
    original_filename,
    status,
    message,
    uploaded_by,
    import_type
)
SELECT
    uploaded_at,
    snapshot_date,
    original_filename,
    'SUCCESS',
    'Импорт завершён.',
    uploaded_by,
    'TILDA'
FROM tilda_statistics_snapshot
WHERE uploaded_by IS NOT NULL;

INSERT INTO import_batch (
    uploaded_at,
    snapshot_date,
    original_filename,
    status,
    message,
    uploaded_by,
    import_type
)
SELECT
    uploaded_at,
    snapshot_date,
    original_filename,
    'SUCCESS',
    'Импорт завершён.',
    uploaded_by,
    'DISTANCE_LEARNING'
FROM distance_learning_snapshot;
