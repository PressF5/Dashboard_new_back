--liquibase formatted sql
--changeset dashboard:005-region-and-spo-statistics

-- Региональная статистика по листу «Общее»
create table region_statistics (
    id bigserial primary key,
    snapshot_id bigint not null
        references statistics_snapshot(id) on delete cascade,
    metrics jsonb not null default '{}'::jsonb,

    constraint uk_region_statistics_snapshot
        unique (snapshot_id)
);

-- Справочник организаций СПО.
-- Не связан со справочниками МСУ и школьных ОО.
create table spo_organization (
    id bigserial primary key,
    name varchar(300) not null unique,
    created_at timestamptz not null default now()
);

-- Статистика организаций СПО
create table spo_statistics (
    id bigserial primary key,
    snapshot_id bigint not null
        references statistics_snapshot(id) on delete cascade,
    organization_id bigint not null
        references spo_organization(id),
    metrics jsonb not null default '{}'::jsonb,

    constraint uk_spo_statistics_snapshot_org
        unique (snapshot_id, organization_id)
);

create index idx_region_statistics_snapshot
    on region_statistics(snapshot_id);

create index idx_spo_statistics_snapshot
    on spo_statistics(snapshot_id);

create index idx_spo_statistics_organization
    on spo_statistics(organization_id);