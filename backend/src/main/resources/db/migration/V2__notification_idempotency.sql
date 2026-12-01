ALTER TABLE public.tasks
    ADD COLUMN overdue_cycle_version bigint DEFAULT 0 NOT NULL;

ALTER TABLE public.notifications
    ADD COLUMN event_id uuid,
    ADD COLUMN overdue_cycle_key varchar(255);

CREATE UNIQUE INDEX ux_notifications_event_id
    ON public.notifications (event_id)
    WHERE event_id IS NOT NULL;

CREATE UNIQUE INDEX ux_notifications_overdue_cycle_key
    ON public.notifications (overdue_cycle_key)
    WHERE overdue_cycle_key IS NOT NULL;
