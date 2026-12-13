package no.nav.tiltakspenger.soknad.api.søknad.infra.repo

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import kotliquery.Session
import kotliquery.queryOf
import kotliquery.sessionOf
import no.nav.tiltakspenger.libs.common.JournalpostId
import no.nav.tiltakspenger.libs.common.SøknadId
import no.nav.tiltakspenger.libs.common.personopplysning.Fnr
import no.nav.tiltakspenger.soknad.api.søknad.Behandlingsresultat
import no.nav.tiltakspenger.soknad.api.søknad.Behandlingsutfall
import no.nav.tiltakspenger.soknad.api.søknad.MottattSøknad
import no.nav.tiltakspenger.soknad.api.søknad.Søknad
import no.nav.tiltakspenger.soknad.api.søknad.SøknadFinnesIkke
import no.nav.tiltakspenger.soknad.api.søknad.SøknadRepo
import no.nav.tiltakspenger.soknad.api.søknad.TidligereSøknad
import no.nav.tiltakspenger.soknad.api.søknad.duplikatAv
import no.nav.tiltakspenger.soknad.api.søknad.jobb.SøknadTilJournalføring
import no.nav.tiltakspenger.soknad.api.søknad.jobb.SøknadTilSaksbehandling
import no.nav.tiltakspenger.soknad.api.søknad.jobb.SøknadUtenSaksnummer
import no.nav.tiltakspenger.soknad.api.søknad.toDbJson
import no.nav.tiltakspenger.soknad.api.søknad.toSpørsmålsbesvarelserDbJson
import no.nav.tiltakspenger.soknad.api.søknad.toSøknadDbJson
import no.nav.tiltakspenger.soknad.api.vedlegg.toDbJson
import no.nav.tiltakspenger.soknad.api.vedlegg.vedleggDbJson
import org.intellij.lang.annotations.Language
import java.time.LocalDateTime
import javax.sql.DataSource

class SøknadPostgresRepo(
    private val dataSource: DataSource,
) : SøknadRepo {
    override fun lagre(mottattSøknad: MottattSøknad) {
        sessionOf(dataSource).use {
            it.transaction { transaction ->
                transaction.lagre(mottattSøknad)
            }
        }
    }

    override fun lagreHvisIkkeDuplikat(mottattSøknad: MottattSøknad): Either<TidligereSøknad, Unit> {
        return sessionOf(dataSource).use {
            it.transaction { transaction ->
                // Låsen slippes når transaksjonen avsluttes, og holder en samtidig innsending fra samme bruker igjen til denne er lagret.
                transaction.run(
                    queryOf(
                        """SELECT pg_advisory_xact_lock(hashtext(:fnr))""",
                        mapOf("fnr" to mottattSøknad.fnr),
                    ).asExecute,
                )
                transaction.hentTidligereSøknader(mottattSøknad.fnr)
                    .duplikatAv(mottattSøknad.søknadSpm)
                    ?.left()
                    ?: transaction.lagre(mottattSøknad).right()
            }
        }
    }

    override fun hentTidligereSøknader(fnr: String, limit: Int): List<TidligereSøknad> {
        return sessionOf(dataSource).use {
            it.hentTidligereSøknader(fnr, limit)
        }
    }

    private fun Session.hentTidligereSøknader(fnr: String, limit: Int = 100): List<TidligereSøknad> {
        return run(
            queryOf(
                //language=SQL
                """
                    SELECT id, opprettet, søknadSpm, behandlingsutfall, behandlingsutfall_vedtak_id, behandlingsutfall_tidspunkt
                    FROM søknad
                    WHERE fnr = :fnr
                    ORDER BY opprettet DESC
                    LIMIT :limit
                """.trimIndent(),
                mapOf("fnr" to fnr, "limit" to limit),
            ).map { row ->
                TidligereSøknad(
                    id = SøknadId.fromString(row.string("id")),
                    mottatt = row.localDateTime("opprettet"),
                    svar = row.string("søknadSpm").toSpørsmålsbesvarelserDbJson(),
                    behandlingsutfall = row.stringOrNull("behandlingsutfall")?.let { resultat ->
                        Behandlingsutfall(
                            resultat = resultat.tilBehandlingsresultat(),
                            tidspunkt = row.localDateTime("behandlingsutfall_tidspunkt"),
                            vedtakId = row.stringOrNull("behandlingsutfall_vedtak_id"),
                        )
                    },
                )
            }.asList,
        )
    }

    override fun lagreBehandlingsutfall(søknadId: SøknadId, behandlingsutfall: Behandlingsutfall): Either<SøknadFinnesIkke, Unit> {
        return sessionOf(dataSource).use {
            it.transaction { transaction ->
                val finnes = transaction.run(
                    queryOf(
                        """SELECT 1 FROM søknad WHERE id = :id FOR UPDATE""",
                        mapOf("id" to søknadId.toString()),
                    ).map { true }.asSingle,
                ) ?: false
                if (!finnes) return@transaction SøknadFinnesIkke.left()
                transaction.run(
                    queryOf(
                        //language=SQL
                        """
                            UPDATE søknad SET
                                behandlingsutfall = :resultat,
                                behandlingsutfall_vedtak_id = :vedtakId,
                                behandlingsutfall_tidspunkt = :tidspunkt
                            WHERE id = :id
                            AND (behandlingsutfall_tidspunkt IS NULL OR behandlingsutfall_tidspunkt <= :tidspunkt)
                        """.trimIndent(),
                        mapOf(
                            "id" to søknadId.toString(),
                            "resultat" to behandlingsutfall.resultat.toDb(),
                            "vedtakId" to behandlingsutfall.vedtakId,
                            "tidspunkt" to behandlingsutfall.tidspunkt,
                        ),
                    ).asUpdate,
                )
                Unit.right()
            }
        }
    }

    private fun Behandlingsresultat.toDb(): String = when (this) {
        Behandlingsresultat.INNVILGELSE -> "INNVILGELSE"
        Behandlingsresultat.AVSLAG -> "AVSLAG"
        Behandlingsresultat.AVBRUTT -> "AVBRUTT"
        Behandlingsresultat.GJENÅPNET -> "GJENÅPNET"
    }

    private fun String.tilBehandlingsresultat(): Behandlingsresultat =
        Behandlingsresultat.entries.single { it.toDb() == this }

    private fun Session.lagre(mottattSøknad: MottattSøknad) {
        run(
            queryOf(
                sqlLagre,
                mapOf(
                    "id" to mottattSøknad.id.toString(),
                    "versjon" to mottattSøknad.versjon,
                    "soknad" to mottattSøknad.søknad?.toDbJson(),
                    "soknadSpm" to mottattSøknad.søknadSpm.toDbJson(),
                    "vedlegg" to mottattSøknad.vedlegg.toDbJson(),
                    "acr" to mottattSøknad.acr,
                    "fnr" to mottattSøknad.fnr,
                    "fornavn" to mottattSøknad.fornavn,
                    "etternavn" to mottattSøknad.etternavn,
                    "sendtTilVedtak" to mottattSøknad.sendtTilVedtak,
                    "journalfort" to mottattSøknad.journalført,
                    "journalpostId" to mottattSøknad.journalpostId?.toString(),
                    "opprettet" to mottattSøknad.opprettet,
                    "saksnummer" to mottattSøknad.saksnummer,
                ),
            ).asUpdate,
        )
    }

    override fun hentIderUtenSaksnummer(limit: Int): List<SøknadId> {
        return sessionOf(dataSource).use {
            it.run(
                queryOf(
                    //language=SQL
                    """
                        SELECT id
                        FROM søknad
                        WHERE saksnummer IS NULL
                          AND eier = 'tp'
                        ORDER BY opprettet
                        LIMIT :limit
                    """.trimIndent(),
                    mapOf("limit" to limit),
                ).map { row -> SøknadId.fromString(row.string("id")) }.asList,
            )
        }
    }

    override fun hentUtenSaksnummer(søknadId: SøknadId): SøknadUtenSaksnummer? {
        return sessionOf(dataSource).use {
            it.run(
                queryOf(
                    //language=SQL
                    """
                        SELECT id, fnr
                        FROM søknad
                        WHERE id = :id
                          AND saksnummer IS NULL
                          AND eier = 'tp'
                    """.trimIndent(),
                    mapOf("id" to søknadId.toString()),
                ).map { row ->
                    SøknadUtenSaksnummer(
                        id = SøknadId.fromString(row.string("id")),
                        fnr = Fnr.fromString(row.string("fnr")),
                    )
                }.asSingle,
            )
        }
    }

    override fun lagreSaksnummer(søknadId: SøknadId, saksnummer: String) {
        sessionOf(dataSource).use {
            it.run(
                queryOf(
                    //language=SQL
                    """
                        UPDATE søknad
                        SET saksnummer = :saksnummer
                        WHERE id = :id
                          AND saksnummer IS NULL
                    """.trimIndent(),
                    mapOf(
                        "id" to søknadId.toString(),
                        "saksnummer" to saksnummer,
                    ),
                ).asUpdate,
            )
        }
    }

    override fun hentIderTilJournalføring(limit: Int): List<SøknadId> {
        return sessionOf(dataSource).use {
            it.run(
                queryOf(
                    //language=SQL
                    """
                        SELECT id
                        FROM søknad
                        WHERE journalført IS NULL
                          AND saksnummer IS NOT NULL
                        ORDER BY opprettet
                        LIMIT :limit
                    """.trimIndent(),
                    mapOf("limit" to limit),
                ).map { row -> SøknadId.fromString(row.string("id")) }.asList,
            )
        }
    }

    override fun hentTilJournalføring(søknadId: SøknadId): SøknadTilJournalføring? {
        return sessionOf(dataSource).use {
            it.run(
                queryOf(
                    //language=SQL
                    """
                        SELECT id, fnr, acr, opprettet, søknadSpm, vedlegg, saksnummer
                        FROM søknad
                        WHERE id = :id
                          AND journalført IS NULL
                          AND saksnummer IS NOT NULL
                    """.trimIndent(),
                    mapOf("id" to søknadId.toString()),
                ).map { row ->
                    SøknadTilJournalføring(
                        id = SøknadId.fromString(row.string("id")),
                        fnr = Fnr.fromString(row.string("fnr")),
                        acr = row.string("acr"),
                        opprettet = row.localDateTime("opprettet"),
                        spørsmålsbesvarelser = row.string("søknadSpm").toSpørsmålsbesvarelserDbJson(),
                        vedlegg = row.string("vedlegg").vedleggDbJson(),
                        saksnummer = row.string("saksnummer"),
                    )
                }.asSingle,
            )
        }
    }

    override fun alderPåEldsteUjournalførteSøknadSekunder(nå: LocalDateTime): Double {
        return sessionOf(dataSource).use {
            it.run(
                queryOf(
                    //language=SQL
                    """
                        SELECT GREATEST(0, COALESCE(EXTRACT(EPOCH FROM (:naa - MIN(opprettet))), 0))::double precision AS alder_sekunder
                        FROM søknad
                        WHERE journalført IS NULL
                          AND saksnummer IS NOT NULL
                    """.trimIndent(),
                    mapOf("naa" to nå),
                ).map { row -> row.double("alder_sekunder") }.asSingle,
            )!!
        }
    }

    override fun markerJournalført(
        søknadId: SøknadId,
        journalpostId: JournalpostId,
        journalført: LocalDateTime,
        fornavn: String,
        etternavn: String,
        søknad: Søknad,
    ) {
        sessionOf(dataSource).use {
            it.run(
                queryOf(
                    //language=SQL
                    """
                        UPDATE søknad
                        SET journalpostId = :journalpostId,
                            journalført = :journalfort,
                            fornavn = :fornavn,
                            etternavn = :etternavn,
                            søknad = :soknad::jsonb
                        WHERE id = :id
                          AND journalført IS NULL
                          AND saksnummer IS NOT NULL
                    """.trimIndent(),
                    mapOf(
                        "id" to søknadId.toString(),
                        "journalpostId" to journalpostId.toString(),
                        "journalfort" to journalført,
                        "fornavn" to fornavn,
                        "etternavn" to etternavn,
                        "soknad" to søknad.toDbJson(),
                    ),
                ).asUpdate,
            )
        }
    }

    override fun hentIderTilSaksbehandling(limit: Int): List<SøknadId> {
        return sessionOf(dataSource).use {
            it.run(
                queryOf(
                    //language=SQL
                    """
                        SELECT id
                        FROM søknad
                        WHERE journalført IS NOT NULL
                          AND sendt_til_vedtak IS NULL
                          AND eier = 'tp'
                        ORDER BY opprettet
                        LIMIT :limit
                    """.trimIndent(),
                    mapOf("limit" to limit),
                ).map { row -> SøknadId.fromString(row.string("id")) }.asList,
            )
        }
    }

    override fun hentTilSaksbehandling(søknadId: SøknadId): SøknadTilSaksbehandling? {
        return sessionOf(dataSource).use {
            it.run(
                queryOf(
                    //language=SQL
                    """
                        SELECT id, søknad, journalpostId, saksnummer
                        FROM søknad
                        WHERE id = :id
                          AND journalført IS NOT NULL
                          AND sendt_til_vedtak IS NULL
                          AND eier = 'tp'
                    """.trimIndent(),
                    mapOf("id" to søknadId.toString()),
                ).map { row ->
                    // Journalføringen setter søknad og journalpostId i samme setning som journalført.
                    // Saksnummer er satt fordi journalføringskøen bare slipper gjennom tiltakspenger-søknader som har saksnummer.
                    SøknadTilSaksbehandling(
                        id = SøknadId.fromString(row.string("id")),
                        søknad = row.string("søknad").toSøknadDbJson(),
                        journalpostId = JournalpostId(row.string("journalpostId")),
                        saksnummer = row.string("saksnummer"),
                    )
                }.asSingle,
            )
        }
    }

    override fun markerSendtTilSaksbehandling(søknadId: SøknadId, sendt: LocalDateTime) {
        sessionOf(dataSource).use {
            it.run(
                queryOf(
                    //language=SQL
                    """
                        UPDATE søknad
                        SET sendt_til_vedtak = :sendt
                        WHERE id = :id
                          AND sendt_til_vedtak IS NULL
                    """.trimIndent(),
                    mapOf(
                        "id" to søknadId.toString(),
                        "sendt" to sendt,
                    ),
                ).asUpdate,
            )
        }
    }

    override fun oppdaterFnr(gammeltFnr: Fnr, nyttFnr: Fnr) {
        sessionOf(dataSource).use {
            it.transaction { transaction ->
                transaction.run(
                    queryOf(
                        """update søknad set fnr = :nytt_fnr where fnr = :gammelt_fnr""",
                        mapOf(
                            "nytt_fnr" to nyttFnr.verdi,
                            "gammelt_fnr" to gammeltFnr.verdi,
                        ),
                    ).asUpdate,
                )
            }
        }
    }

    @Language("PostgreSQL")
    private val sqlLagre =
        """
        INSERT INTO søknad (
            id,
            versjon,
            søknad,
            søknadSpm,
            vedlegg,
            acr,
            fnr,
            fornavn,
            etternavn,
            sendt_til_vedtak,
            journalført,
            journalpostId,
            opprettet,
            saksnummer
        ) VALUES (
            :id,
            :versjon,
            :soknad::jsonb,
            :soknadSpm::jsonb,
            :vedlegg::jsonb,
            :acr,
            :fnr,
            :fornavn,
            :etternavn,
            :sendtTilVedtak,
            :journalfort,
            :journalpostId,
            :opprettet,
            :saksnummer
        )
        """.trimIndent()
}
