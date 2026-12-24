--liquibase formatted sql
--changeset dashboard:012-distance-learning-statistics

CREATE TABLE distance_learning_snapshot (
    id BIGSERIAL PRIMARY KEY,
    snapshot_date DATE NOT NULL,
    uploaded_by BIGINT NOT NULL REFERENCES admin_user(id) ON DELETE CASCADE,
    original_filename VARCHAR(255) NOT NULL,
    uploaded_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_distance_learning_snapshot_owner_date UNIQUE (uploaded_by, snapshot_date)
);

CREATE TABLE distance_learning_metric (
    id BIGSERIAL PRIMARY KEY,
    snapshot_id BIGINT NOT NULL REFERENCES distance_learning_snapshot(id) ON DELETE CASCADE,
    metric_key VARCHAR(180) NOT NULL,
    section_code VARCHAR(30) NOT NULL,
    parent_key VARCHAR(180),
    label VARCHAR(1000) NOT NULL,
    note VARCHAR(1000),
    metric_value NUMERIC(18, 4),
    display_order INTEGER NOT NULL,
    CONSTRAINT uk_distance_learning_snapshot_metric UNIQUE (snapshot_id, metric_key)
);

CREATE INDEX idx_distance_learning_snapshot_date
    ON distance_learning_snapshot(snapshot_date DESC);
CREATE INDEX idx_distance_learning_metric_snapshot
    ON distance_learning_metric(snapshot_id, display_order);
