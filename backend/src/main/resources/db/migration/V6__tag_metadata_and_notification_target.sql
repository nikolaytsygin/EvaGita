ALTER TABLE tags ADD COLUMN color varchar(7), ADD COLUMN description text;
ALTER TABLE notifications ADD COLUMN task_id bigint;
