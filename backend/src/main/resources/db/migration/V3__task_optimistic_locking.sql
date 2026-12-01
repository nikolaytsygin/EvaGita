ALTER TABLE public.tasks
    ADD COLUMN task_version bigint DEFAULT 0 NOT NULL;
