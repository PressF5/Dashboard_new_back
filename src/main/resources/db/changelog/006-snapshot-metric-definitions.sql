--liquibase formatted sql
--changeset dashboard:006-snapshot-metric-definitions

create table snapshot_metric_definition (
    id bigserial primary key,
    snapshot_id bigint not null
        references statistics_snapshot(id) on delete cascade,
    metric_key varchar(80) not null,
    label varchar(300) not null,
    metric_order integer not null,
    category_key varchar(80) not null,
    category_label varchar(200) not null,
    unit varchar(30),
    is_percentage boolean not null default false,

    constraint uk_snapshot_metric_definition
        unique (snapshot_id, metric_key)
);

create index idx_snapshot_metric_definition_snapshot_order
    on snapshot_metric_definition(snapshot_id, metric_order);

-- Переносим существующие определения школьных показателей
-- для уже загруженных снимков.
insert into snapshot_metric_definition (
    snapshot_id,
    metric_key,
    label,
    metric_order,
    category_key,
    category_label,
    unit,
    is_percentage
)
select
    s.id,
    dm.metric_key,
    dm.label,
    dm.metric_order,
    dm.category_key,
    dm.category_label,
    dm.unit,
    dm.is_percentage
from statistics_snapshot s
cross join dashboard_metric dm
where dm.metric_key like 'metric\_%' escape '\';

-- Для уже загруженных снимков восстанавливаем
-- определения показателей СПО, которые сейчас заданы в коде.
insert into snapshot_metric_definition (
    snapshot_id,
    metric_key,
    label,
    metric_order,
    category_key,
    category_label,
    unit,
    is_percentage
)
select
    s.id,
    definitions.metric_key,
    definitions.label,
    definitions.metric_order,
    definitions.category_key,
    definitions.category_label,
    definitions.unit,
    definitions.is_percentage
from statistics_snapshot s
cross join (
    values
        ('spo_metric_1', 'Наличие расписания', 1, 'group_заполнение_журнала', 'Заполнение журнала', null, false),
        ('spo_metric_2', 'Ведение планирования', 2, 'group_заполнение_журнала', 'Заполнение журнала', null, false),
        ('spo_metric_3', 'Ведение журнала', 3, 'group_заполнение_журнала', 'Заполнение журнала', null, false),
        ('spo_metric_4', 'Оценки за работу на уроке', 4, 'group_заполнение_журнала', 'Заполнение журнала', null, false),
        ('spo_metric_5', 'Классов', 5, 'group_питание', 'Питание', null, false),
        ('spo_metric_6', 'Всего обучающихся с питанием', 6, 'group_питание', 'Питание', null, false),
        ('spo_metric_7', 'Охвачено детей питанием', 7, 'group_питание', 'Питание', null, false),
        ('spo_metric_8', '%', 8, 'group_питание', 'Питание', '%', true),
        ('spo_metric_9', 'Нет данных', 9, 'group_питание', 'Питание', null, false)
) as definitions(
    metric_key,
    label,
    metric_order,
    category_key,
    category_label,
    unit,
    is_percentage
);
