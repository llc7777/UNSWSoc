-- Preserve exact identifiers, existing rows and the nullable unique index.
ALTER TABLE users ALTER COLUMN student_id TYPE VARCHAR(128);
