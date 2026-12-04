-- Optional location link; no existing task or reference is rewritten.
ALTER TABLE tasks ADD COLUMN location_url VARCHAR(2048);
