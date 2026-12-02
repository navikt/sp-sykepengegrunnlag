ALTER TABLE sykepengegrunnlag
    ADD COLUMN fastsatt_tidspunkt TIMESTAMPTZ;

CREATE TABLE migreringslogg
(
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    fødselsnummer    VARCHAR(11) NOT NULL,
    antall_fra_spleis INTEGER     NOT NULL,
    antall_nye       INTEGER     NOT NULL,
    opprettet        TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX migreringslogg_fødselsnummer_idx ON migreringslogg (fødselsnummer);
