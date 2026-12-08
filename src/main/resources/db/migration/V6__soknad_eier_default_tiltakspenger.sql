-- Alle nye søknader eies av tiltakspenger. Arena tar ikke imot nye søknader.
-- Kolonnen blir stående, fordi gamle arena-søknader har saksnummer null og ikke skal plukkes av saksnummerjobben.
ALTER TABLE søknad ALTER COLUMN eier SET DEFAULT 'tp';

-- Delvise indekser for køene til de tre søknadsjobbene.
-- Predikatet må være likt where-klausulen i køspørringen, ellers bruker ikke Postgres indeksen.
-- id er med i indeksen slik at køspørringen kan svares fra indeksen alene.
CREATE INDEX søknad_ko_saksnummer_idx ON søknad (opprettet, id)
    WHERE saksnummer IS NULL AND eier = 'tp';

-- Bare søknader med saksnummer journalføres, og alle arena-søknader i prod er allerede journalført.
CREATE INDEX søknad_ko_journalforing_idx ON søknad (opprettet, id)
    WHERE journalført IS NULL AND saksnummer IS NOT NULL;

CREATE INDEX søknad_ko_sending_idx ON søknad (opprettet, id)
    WHERE journalført IS NOT NULL AND sendt_til_vedtak IS NULL AND eier = 'tp';
