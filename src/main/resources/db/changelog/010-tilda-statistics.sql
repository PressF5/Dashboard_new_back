--liquibase formatted sql
--changeset dashboard:010-tilda-statistics

CREATE TABLE tilda_subject (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    page_url VARCHAR(500) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    display_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_tilda_subject_name UNIQUE (name)
);

CREATE TABLE tilda_statistics_snapshot (
    id BIGSERIAL PRIMARY KEY,
    snapshot_date DATE NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    uploaded_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_tilda_statistics_snapshot_date UNIQUE (snapshot_date)
);

CREATE TABLE tilda_statistics_item (
    id BIGSERIAL PRIMARY KEY,
    snapshot_id BIGINT NOT NULL REFERENCES tilda_statistics_snapshot(id) ON DELETE CASCADE,
    subject_id BIGINT NOT NULL REFERENCES tilda_subject(id),
    views BIGINT NOT NULL CHECK (views >= 0),
    CONSTRAINT uk_tilda_statistics_snapshot_subject UNIQUE (snapshot_id, subject_id)
);

CREATE INDEX idx_tilda_statistics_item_snapshot ON tilda_statistics_item(snapshot_id);
CREATE INDEX idx_tilda_statistics_item_subject ON tilda_statistics_item(subject_id);

INSERT INTO tilda_subject (name, page_url, display_order) VALUES
('Русский язык', '/russian', 1),
('Математика (база)', '/mathematicsbase', 2),
('Математика (профиль)', '/mathematicsprof', 3),
('Литература', '/literature', 4),
('История', '/history', 5),
('Обществознание', '/social', 6),
('Английский', '/english', 7),
('Французский', '/french', 8),
('Немецкий', '/german', 9),
('География', '/geography', 10),
('Биология', '/biology', 11),
('Химия', '/chemical', 12),
('Физика', '/physics', 13),
('Информатика', '/informatics', 14);
