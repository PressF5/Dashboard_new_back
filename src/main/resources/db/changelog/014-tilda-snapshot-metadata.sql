--liquibase formatted sql
--changeset dashboard:014-tilda-snapshot-metadata

ALTER TABLE tilda_statistics_item
    ADD COLUMN snapshot_subject_name VARCHAR(200),
    ADD COLUMN snapshot_page_url VARCHAR(500),
    ADD COLUMN snapshot_display_order INTEGER;

UPDATE tilda_statistics_item item
SET snapshot_subject_name = subject.name,
    snapshot_page_url = subject.page_url,
    snapshot_display_order = subject.display_order
FROM tilda_subject subject
WHERE subject.id = item.subject_id;

ALTER TABLE tilda_statistics_item
    ALTER COLUMN snapshot_subject_name SET NOT NULL,
    ALTER COLUMN snapshot_page_url SET NOT NULL,
    ALTER COLUMN snapshot_display_order SET NOT NULL;

