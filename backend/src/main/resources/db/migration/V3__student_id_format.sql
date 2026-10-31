-- A student ID is stored as a lowercase "z" and seven digits (StudentId in the backend). Rows written before
-- the backend standardised sign-in IDs may differ in case or have surrounding whitespace; those are rewritten.
-- The whitespace is exactly what Java's String.strip() removes (Character.isWhitespace), so a value the backend
-- would accept at sign-in is also accepted here. Anything that still is not a zID, or that would collide once
-- standardised, stops the migration with the counts below instead of being altered or deleted. Fix those rows by
-- hand, then start the backend again. No ID is ever written to the error text.
-- Temporary (session-scoped), replaced if a pooled connection still has one, and dropped below.
CREATE OR REPLACE FUNCTION pg_temp.canonical_student_id(raw TEXT) RETURNS TEXT AS $$
    SELECT lower(regexp_replace(raw,
        '^[\u0009-\u000d\u001c-\u001f   -  -    　]+|'
        || '[\u0009-\u000d\u001c-\u001f   -  -    　]+$', '', 'g'));
$$ LANGUAGE sql IMMUTABLE;

DO $$
DECLARE
    malformed INTEGER;
    clashing INTEGER;
BEGIN
    SELECT count(*) INTO malformed FROM users
    WHERE student_id IS NOT NULL
        AND pg_temp.canonical_student_id(student_id) !~ '^z[0-9]{7}$';
    IF malformed > 0 THEN
        RAISE EXCEPTION 'V3 refused: % users have a student_id that is not a zID (z and seven digits)', malformed;
    END IF;

    SELECT count(*) INTO clashing FROM (
        SELECT 1 FROM users WHERE student_id IS NOT NULL
        GROUP BY pg_temp.canonical_student_id(student_id) HAVING count(*) > 1) duplicated;
    IF clashing > 0 THEN
        RAISE EXCEPTION 'V3 refused: % student IDs belong to more than one user once case and whitespace are ignored', clashing;
    END IF;
END $$;

UPDATE users SET student_id = pg_temp.canonical_student_id(student_id)
WHERE student_id IS NOT NULL AND student_id <> pg_temp.canonical_student_id(student_id);

DROP FUNCTION pg_temp.canonical_student_id(TEXT);

ALTER TABLE users ALTER COLUMN student_id TYPE VARCHAR(8);
ALTER TABLE users ADD CONSTRAINT ck_users_student_id_format
    CHECK (student_id IS NULL OR student_id ~ '^z[0-9]{7}$');
