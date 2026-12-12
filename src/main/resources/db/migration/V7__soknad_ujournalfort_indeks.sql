CREATE INDEX IF NOT EXISTS idx_soknad_ujournalfort_opprettet
    ON søknad (opprettet)
    WHERE journalført IS NULL AND saksnummer IS NOT NULL;
