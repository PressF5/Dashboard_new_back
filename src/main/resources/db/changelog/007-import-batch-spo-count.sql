--liquibase formatted sql
--changeset dashboard:007-import-batch-spo-count

alter table import_batch
    add column spo_organizations_read integer not null default 0;
