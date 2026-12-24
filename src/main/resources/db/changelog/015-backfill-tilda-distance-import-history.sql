--liquibase formatted sql
--changeset dashboard:015-backfill-tilda-distance-import-history

-- У дистанционного обучения владелец снимка сохранялся корректно.
-- Переносим существующие успешные загрузки в общую историю.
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

-- Старые снимки Tilda не переносим: предыдущая миграция могла назначить
-- их первому администратору, поэтому достоверный владелец неизвестен.
