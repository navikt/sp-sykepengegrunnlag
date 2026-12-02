LOCK TABLE sykepengegrunnlag IN ACCESS EXCLUSIVE MODE;

UPDATE sykepengegrunnlag
SET fastsatt_tidspunkt = opprettet
WHERE fastsatt_tidspunkt IS NULL;

ALTER TABLE sykepengegrunnlag
    ALTER COLUMN fastsatt_tidspunkt SET NOT NULL;
