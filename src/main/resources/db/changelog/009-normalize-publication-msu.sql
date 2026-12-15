--liquibase formatted sql
--changeset dashboard:009-normalize-publication-msu

-- 1. Создаём карту объединения старых записей.
-- В качестве основной записи выбираем запись с минимальным id.

CREATE TEMP TABLE publication_msu_merge_map
ON COMMIT DROP AS
SELECT
    id AS old_id,
    MIN(id) OVER (
        PARTITION BY LOWER(
            REGEXP_REPLACE(
                BTRIM(name),
                '[[:space:]]+',
                ' ',
                'g'
            )
        )
    ) AS canonical_id
FROM publication_msu;

-- 2. Создаём таблицу соответствия кодов МСУ.

CREATE TABLE publication_msu_source_code (
    id BIGSERIAL PRIMARY KEY,
    publication_msu_id BIGINT NOT NULL,
    source_code VARCHAR(40) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_publication_msu_source_code_msu
        FOREIGN KEY (publication_msu_id)
        REFERENCES publication_msu(id)
        ON DELETE CASCADE,

    CONSTRAINT uk_publication_msu_source_code_code
        UNIQUE (source_code)
);

-- 3. Переносим коды сразу на канонические записи.
-- Старый уникальный индекс гарантирует уникальность непустых кодов.

INSERT INTO publication_msu_source_code (
    publication_msu_id,
    source_code
)
SELECT
    mm.canonical_id,
    TRIM(pm.source_code)
FROM publication_msu pm
JOIN publication_msu_merge_map mm
    ON mm.old_id = pm.id
WHERE NULLIF(TRIM(pm.source_code), '') IS NOT NULL;

-- 4. Сохраняем активность:
-- если хотя бы одна объединяемая запись активна,
-- каноническая запись также должна быть активной.

UPDATE publication_msu canonical
SET active = merged.active
FROM (
    SELECT
        mm.canonical_id,
        BOOL_OR(pm.active) AS active
    FROM publication_msu pm
    JOIN publication_msu_merge_map mm
        ON mm.old_id = pm.id
    GROUP BY mm.canonical_id
) merged
WHERE canonical.id = merged.canonical_id;

-- 5. Переназначаем статистику на канонические записи.

UPDATE publication_msu_statistics s
SET publication_msu_id = mm.canonical_id
FROM publication_msu_merge_map mm
WHERE s.publication_msu_id = mm.old_id
  AND mm.old_id <> mm.canonical_id;

-- 6. Удаляем старые дублирующиеся записи.

DELETE FROM publication_msu pm
USING publication_msu_merge_map mm
WHERE pm.id = mm.old_id
  AND mm.old_id <> mm.canonical_id;

-- 7. Удаляем старый индекс и колонку source_code.

DROP INDEX IF EXISTS uk_publication_msu_source_code;

ALTER TABLE publication_msu
    DROP COLUMN source_code;

-- 8. Добавляем уникальность нормализованного названия.

CREATE UNIQUE INDEX uk_publication_msu_normalized_name
ON publication_msu (
    LOWER(
        REGEXP_REPLACE(
            BTRIM(name),
            '[[:space:]]+',
            ' ',
            'g'
        )
    )
);

-- 9. Индекс для поиска всех кодов конкретного МСУ.

CREATE INDEX idx_publication_msu_source_code_msu
ON publication_msu_source_code(publication_msu_id);