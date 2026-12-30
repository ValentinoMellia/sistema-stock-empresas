-- When the person last chose another password. Empty if they never did. The sessions opened before it are closed.
ALTER TABLE app_user ADD COLUMN password_changed_at timestamptz;
