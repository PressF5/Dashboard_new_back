--liquibase formatted sql
--changeset dashboard:011-tilda-admin-ownership

ALTER TABLE tilda_statistics_snapshot
    ADD COLUMN uploaded_by BIGINT;

UPDATE tilda_statistics_snapshot
SET uploaded_by = (
    SELECT MIN(admin.id)
    FROM admin_user admin
    JOIN admin_role role ON role.id = admin.role_id
    WHERE role.code = 'TILDA_ADMIN'
)
WHERE uploaded_by IS NULL
  AND EXISTS (
    SELECT 1 FROM admin_user admin
    JOIN admin_role role ON role.id = admin.role_id
    WHERE role.code = 'TILDA_ADMIN'
  );

ALTER TABLE tilda_statistics_snapshot
    ADD CONSTRAINT fk_tilda_snapshot_uploaded_by
    FOREIGN KEY (uploaded_by) REFERENCES admin_user(id) ON DELETE SET NULL;

ALTER TABLE tilda_statistics_snapshot
    DROP CONSTRAINT IF EXISTS uk_tilda_statistics_snapshot_date;

CREATE UNIQUE INDEX uk_tilda_statistics_snapshot_owner_date
    ON tilda_statistics_snapshot(uploaded_by, snapshot_date);

-- Удаляем только старые предзаполненные записи, которые ещё не использовались
-- ни в одном снимке. Реальные данные и связанные предметы не затрагиваются.
DELETE FROM tilda_subject subject
WHERE subject.name IN (
    'Русский язык', 'Математика (база)', 'Математика (профиль)',
    'Литература', 'История', 'Обществознание', 'Английский',
    'Французский', 'Немецкий', 'География', 'Биология',
    'Химия', 'Физика', 'Информатика'
)
AND NOT EXISTS (
    SELECT 1 FROM tilda_statistics_item item WHERE item.subject_id = subject.id
);
