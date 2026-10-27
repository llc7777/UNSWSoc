-- A student ID is stored as a lowercase "z" and seven digits (StudentId in the backend). Rows written before
-- the backend standardised sign-in IDs may differ in case or have surrounding whitespace; those are rewritten.
-- Anything that still is not a zID, or that would collide once standardised, stops the migration with the
-- counts below instead of being altered or deleted. Fix those rows by hand, then start the backend again.
DO $$
DECLARE
    malformed INTEGER;
    clashing INTEGER;
BEGIN
    SELECT count(*) INTO malformed FROM users
    WHERE student_id IS NOT NULL
        AND lower(btrim(student_id, E' \t\r\n')) !~ '^z[0-9]{7}$';
    IF malformed > 0 THEN
        RAISE EXCEPTION 'V3 refused: % users have a student_id that is not a zID (z and seven digits)', malformed;
    END IF;

    SELECT count(*) INTO clashing FROM (
        SELECT 1 FROM users WHERE student_id IS NOT NULL
        GROUP BY lower(btrim(student_id, E' \t\r\n')) HAVING count(*) > 1) duplicated;
    IF clashing > 0 THEN
        RAISE EXCEPTION 'V3 refused: % student IDs belong to more than one user once case and whitespace are ignored', clashing;
    END IF;
END $$;

UPDATE users SET student_id = lower(btrim(student_id, E' \t\r\n'))
WHERE student_id IS NOT NULL AND student_id <> lower(btrim(student_id, E' \t\r\n'));

ALTER TABLE users ALTER COLUMN student_id TYPE VARCHAR(8);
ALTER TABLE users ADD CONSTRAINT ck_users_student_id_format
    CHECK (student_id IS NULL OR student_id ~ '^z[0-9]{7}$');
