--liquibase formatted sql
--changeset dashboard:008-publication-msu-dictionary

CREATE TABLE publication_msu (
    id BIGSERIAL PRIMARY KEY,
    source_code VARCHAR(40),
    name VARCHAR(200) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX uk_publication_msu_source_code
    ON publication_msu(source_code)
    WHERE source_code IS NOT NULL;

CREATE INDEX idx_publication_msu_name
    ON publication_msu(name);

-- Начальный набор МСУ. Справочник остаётся расширяемым.
INSERT INTO publication_msu (name)
VALUES
    ('Тельмановский м.о.'),
    ('г.о. Горловка'),
    ('Мангушский м.о.'),
    ('г.о. Мариуполь'),
    ('г.о. Енакиево'),
    ('г.о. Дебальцево'),
    ('г.о. Харцызск'),
    ('г.о. Иловайск'),
    ('Старобешевский м.о.'),
    ('Шахтерский м.о.'),
    ('Амвросиевский м.о.'),
    ('г.о. Макеевка'),
    ('г.о. Докучаевск'),
    ('Волновахский м.о.'),
    ('г.о. Донецк');

-- Если название уже совпадает с начальным справочником,
-- присваиваем ему код из последнего загруженного снимка.
WITH latest_codes AS (
    SELECT DISTINCT ON (TRIM(m.name))
           TRIM(m.name) AS name,
           NULLIF(TRIM(s.source_code), '') AS source_code
    FROM publication_msu_statistics s
    JOIN msu m ON m.id = s.msu_id
    WHERE NULLIF(TRIM(s.source_code), '') IS NOT NULL
    ORDER BY TRIM(m.name), s.snapshot_id DESC, s.id DESC
)
UPDATE publication_msu pm
SET source_code = lc.source_code
FROM latest_codes lc
WHERE pm.name = lc.name
  AND pm.source_code IS NULL
  AND NOT EXISTS (
      SELECT 1
      FROM publication_msu existing
      WHERE existing.source_code = lc.source_code
  );

-- Создаём записи для остальных кодов, найденных в исторических снимках.
-- Один код соответствует одному МСУ; название берём из последнего снимка.
WITH latest_codes AS (
    SELECT DISTINCT ON (TRIM(s.source_code))
           TRIM(s.source_code) AS source_code,
           TRIM(m.name) AS name
    FROM publication_msu_statistics s
    JOIN msu m ON m.id = s.msu_id
    WHERE NULLIF(TRIM(s.source_code), '') IS NOT NULL
    ORDER BY TRIM(s.source_code), s.snapshot_id DESC, s.id DESC
)
INSERT INTO publication_msu (source_code, name)
SELECT lc.source_code, lc.name
FROM latest_codes lc
WHERE NOT EXISTS (
    SELECT 1
    FROM publication_msu pm
    WHERE pm.source_code = lc.source_code
);

-- Для старых записей без кода создаём справочные записи по названию.
INSERT INTO publication_msu (name)
SELECT DISTINCT TRIM(m.name)
FROM publication_msu_statistics s
JOIN msu m ON m.id = s.msu_id
WHERE NULLIF(TRIM(s.source_code), '') IS NULL
  AND NOT EXISTS (
      SELECT 1
      FROM publication_msu pm
      WHERE pm.name = TRIM(m.name)
  );

-- Добавляем новый FK, пока не удаляя старый.
ALTER TABLE publication_msu_statistics
    ADD COLUMN publication_msu_id BIGINT;

-- Основное сопоставление — по постоянному коду.
UPDATE publication_msu_statistics s
SET publication_msu_id = pm.id
FROM publication_msu pm
WHERE NULLIF(TRIM(s.source_code), '') IS NOT NULL
  AND pm.source_code = TRIM(s.source_code);

-- Резервное сопоставление для старых строк без кода — по названию.
UPDATE publication_msu_statistics s
SET publication_msu_id = pm.id
FROM msu old_msu
JOIN publication_msu pm ON pm.name = old_msu.name
WHERE s.msu_id = old_msu.id
  AND NULLIF(TRIM(s.source_code), '') IS NULL;

-- Не допускаем потери строк при миграции.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM publication_msu_statistics
        WHERE publication_msu_id IS NULL
    ) THEN
        RAISE EXCEPTION
            'Migration 008 aborted: some publication statistics have no publication_msu mapping';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM publication_msu_statistics
        GROUP BY snapshot_id, publication_msu_id
        HAVING COUNT(*) > 1
    ) THEN
        RAISE EXCEPTION
            'Migration 008 aborted: duplicate publication statistics for snapshot and publication MSU';
    END IF;
END $$;

ALTER TABLE publication_msu_statistics
    ALTER COLUMN publication_msu_id SET NOT NULL;

ALTER TABLE publication_msu_statistics
    ADD CONSTRAINT fk_publication_statistics_publication_msu
        FOREIGN KEY (publication_msu_id)
        REFERENCES publication_msu(id);

ALTER TABLE publication_msu_statistics
    ADD CONSTRAINT uk_publication_snapshot_publication_msu
        UNIQUE (snapshot_id, publication_msu_id);

CREATE INDEX idx_publication_statistics_publication_msu
    ON publication_msu_statistics(publication_msu_id);

-- Старую связь удаляем только после успешного переноса.
ALTER TABLE publication_msu_statistics
    DROP CONSTRAINT IF EXISTS uk_publication_snapshot_msu;

ALTER TABLE publication_msu_statistics
    DROP CONSTRAINT IF EXISTS publication_msu_statistics_msu_id_fkey;

ALTER TABLE publication_msu_statistics
    DROP COLUMN msu_id;

-- source_code теперь хранится в справочнике.
ALTER TABLE publication_msu_statistics
    DROP COLUMN source_code;