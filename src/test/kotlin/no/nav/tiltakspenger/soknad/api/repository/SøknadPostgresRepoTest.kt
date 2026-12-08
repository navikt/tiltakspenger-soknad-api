package no.nav.tiltakspenger.soknad.api.repository

import arrow.core.left
import arrow.core.right
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotliquery.queryOf
import kotliquery.sessionOf
import no.nav.tiltakspenger.libs.common.JournalpostId
import no.nav.tiltakspenger.libs.common.SøknadId
import no.nav.tiltakspenger.libs.common.fixedClock
import no.nav.tiltakspenger.libs.common.nå
import no.nav.tiltakspenger.libs.common.personopplysning.Fnr
import no.nav.tiltakspenger.libs.common.random
import no.nav.tiltakspenger.soknad.api.db.testDatabaseManager
import no.nav.tiltakspenger.soknad.api.soknad.Behandlingsresultat
import no.nav.tiltakspenger.soknad.api.soknad.Behandlingsutfall
import no.nav.tiltakspenger.soknad.api.soknad.Oppholdssted
import no.nav.tiltakspenger.soknad.api.soknad.Periode
import no.nav.tiltakspenger.soknad.api.soknad.RegistrertBarn
import no.nav.tiltakspenger.soknad.api.soknad.SpørsmålsbesvarelserDTO
import no.nav.tiltakspenger.soknad.api.soknad.SøknadFinnesIkke
import no.nav.tiltakspenger.soknad.api.soknad.SøknadPostgresRepo
import no.nav.tiltakspenger.soknad.api.soknad.TidligereSøknad
import no.nav.tiltakspenger.soknad.api.soknad.jobb.SøknadTilSaksbehandling
import no.nav.tiltakspenger.soknad.api.soknad.jobb.SøknadUtenSaksnummer
import no.nav.tiltakspenger.soknad.api.soknad.validering.barnetillegg
import no.nav.tiltakspenger.soknad.api.soknad.validering.spørsmålsbesvarelser
import no.nav.tiltakspenger.soknad.api.soknad.validering.søknad
import no.nav.tiltakspenger.soknad.api.soknad.validering.tiltak
import no.nav.tiltakspenger.soknad.api.testutils.nyttTestFødselsnummer
import no.nav.tiltakspenger.soknad.api.util.genererMottattSøknadForTest
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.sql.DataSource

class SøknadPostgresRepoTest {
    private fun withCleanDb(test: (SøknadPostgresRepo) -> Unit) {
        testDatabaseManager.withMigratedDb(runIsolated = true) { dataSource ->
            test(SøknadPostgresRepo(dataSource))
        }
    }

    private fun withCleanDbAndDataSource(test: (SøknadPostgresRepo, DataSource) -> Unit) {
        testDatabaseManager.withMigratedDb(runIsolated = true) { dataSource ->
            test(SøknadPostgresRepo(dataSource), dataSource)
        }
    }

    @Nested
    inner class KanLagreSøknad {
        @Test
        fun `lagrer en helt vanlig søknad`() = withCleanDbAndDataSource { søknadRepo, dataSource ->
            val nå = nå(fixedClock)
            val mottattSøknad = genererMottattSøknadForTest(
                opprettet = nå,
            )
            søknadRepo.lagre(mottattSøknad)
            val actual = dataSource.hentSøknad(mottattSøknad.id)
            actual shouldBe mottattSøknad
        }

        @Test
        fun `kan lagre og hente en søknad som ikke har fnr i barnetillegg`() = withCleanDbAndDataSource { søknadRepo, dataSource ->
            val nå = nå(fixedClock)
            val mottattSøknad = genererMottattSøknadForTest(
                opprettet = nå,
                søknadSpm = spørsmålsbesvarelser(
                    barnetillegg = barnetillegg(
                        registrerteBarnSøktBarnetilleggFor = listOf(
                            RegistrertBarn(
                                fnr = null,
                                fornavn = "quot",
                                mellomnavn = "latine",
                                etternavn = "conclusionemque",
                                fødselsdato = LocalDate.now(fixedClock),
                                oppholdInnenforEøs = false,
                                oppholdssted = null,
                            ),
                        ),
                    ),
                ),
            )
            søknadRepo.lagre(mottattSøknad)
            val actual = dataSource.hentSøknad(mottattSøknad.id)
            actual shouldBe mottattSøknad
        }

        @Test
        fun `kan lagre og hente en søknad som har fnr i barnetillegg`() = withCleanDbAndDataSource { søknadRepo, dataSource ->
            val nå = nå(fixedClock)
            val mottattSøknad = genererMottattSøknadForTest(
                opprettet = nå,
                søknadSpm = spørsmålsbesvarelser(
                    barnetillegg = barnetillegg(
                        registrerteBarnSøktBarnetilleggFor = listOf(
                            RegistrertBarn(
                                fnr = "potenti",
                                fornavn = "quot",
                                mellomnavn = "latine",
                                etternavn = "conclusionemque",
                                fødselsdato = LocalDate.now(fixedClock),
                                oppholdInnenforEøs = null,
                                oppholdssted = Oppholdssted.IKKE_EØS_LAND,
                            ),
                        ),
                    ),
                ),
            )
            søknadRepo.lagre(mottattSøknad)
            val actual = dataSource.hentSøknad(mottattSøknad.id)
            actual shouldBe mottattSøknad
        }

        @Test
        fun `kan lagre og hente svaret på om søkeren søker barnetillegg`() = withCleanDbAndDataSource { søknadRepo, dataSource ->
            listOf(true, false).forEach { søkerOmBarnetillegg ->
                val mottattSøknad = genererMottattSøknadForTest(
                    opprettet = nå(fixedClock),
                    søknadSpm = spørsmålsbesvarelser(
                        barnetillegg = barnetillegg(
                            søkerOmBarnetillegg = søkerOmBarnetillegg,
                            registrerteBarnSøktBarnetilleggFor = if (søkerOmBarnetillegg) {
                                listOf(
                                    RegistrertBarn(
                                        fnr = "potenti",
                                        fornavn = "quot",
                                        mellomnavn = null,
                                        etternavn = "conclusionemque",
                                        fødselsdato = LocalDate.now(fixedClock),
                                        oppholdInnenforEøs = null,
                                        oppholdssted = Oppholdssted.NORGE,
                                    ),
                                )
                            } else {
                                emptyList()
                            },
                        ),
                    ),
                )
                søknadRepo.lagre(mottattSøknad)
                val actual = dataSource.hentSøknad(mottattSøknad.id)
                actual shouldBe mottattSøknad
                actual!!.søknadSpm.barnetillegg.søkerOmBarnetillegg shouldBe søkerOmBarnetillegg
            }
        }
    }

    @Test
    fun `lagrer mottatt søknad, journalfører og sender til saksbehandling-api`() = withCleanDb { søknadRepo ->
        val nå = nå(fixedClock)
        val søknad = søknad()
        val mottattSøknad = genererMottattSøknadForTest(opprettet = nå, saksnummer = null)
        søknadRepo.lagre(mottattSøknad)

        // Søknaden havner hos saksnummerjobben fordi eier får standardverdien fra databasen.
        søknadRepo.hentUtenSaksnummer(mottattSøknad.id) shouldBe SøknadUtenSaksnummer(id = mottattSøknad.id, fnr = Fnr.fromString(mottattSøknad.fnr))
        søknadRepo.hentTilJournalføring(mottattSøknad.id) shouldBe null

        søknadRepo.lagreSaksnummer(mottattSøknad.id, "12345")

        søknadRepo.hentUtenSaksnummer(mottattSøknad.id) shouldBe null
        søknadRepo.hentTilJournalføring(mottattSøknad.id)?.saksnummer shouldBe "12345"

        søknadRepo.markerJournalført(
            søknadId = mottattSøknad.id,
            journalpostId = JournalpostId("123"),
            journalført = nå,
            fornavn = "fornavn",
            etternavn = "etternavn",
            søknad = søknad,
        )

        søknadRepo.hentTilJournalføring(mottattSøknad.id) shouldBe null
        søknadRepo.hentTilSaksbehandling(mottattSøknad.id) shouldBe SøknadTilSaksbehandling(
            id = mottattSøknad.id,
            søknad = søknad,
            journalpostId = JournalpostId("123"),
            saksnummer = "12345",
        )

        søknadRepo.markerSendtTilSaksbehandling(mottattSøknad.id, nå)

        søknadRepo.hentTilSaksbehandling(mottattSøknad.id) shouldBe null
    }

    @Test
    fun `arena-søknad uten saksnummer hentes ikke til jobbene og journalføres ikke`() = withCleanDbAndDataSource { søknadRepo, dataSource ->
        val nå = nå(fixedClock)
        val mottattSøknad = genererMottattSøknadForTest(opprettet = nå, saksnummer = null)
        søknadRepo.lagre(mottattSøknad)
        dataSource.markerSomArenasøknad(mottattSøknad.id)

        søknadRepo.hentUtenSaksnummer(mottattSøknad.id) shouldBe null
        søknadRepo.hentTilJournalføring(mottattSøknad.id) shouldBe null

        søknadRepo.markerJournalført(
            søknadId = mottattSøknad.id,
            journalpostId = JournalpostId("123"),
            journalført = nå,
            fornavn = "fornavn",
            etternavn = "etternavn",
            søknad = søknad(),
        )

        dataSource.hentSøknad(mottattSøknad.id)?.journalført shouldBe null
        søknadRepo.hentTilSaksbehandling(mottattSøknad.id) shouldBe null
    }

    @Test
    fun `markerJournalført overskriver ikke en søknad som allerede er journalført`() = withCleanDbAndDataSource { søknadRepo, dataSource ->
        val nå = nå(fixedClock)
        val mottattSøknad = genererMottattSøknadForTest(opprettet = nå, saksnummer = "12345")
        søknadRepo.lagre(mottattSøknad)
        val journalfør = { journalpostId: String ->
            søknadRepo.markerJournalført(
                søknadId = mottattSøknad.id,
                journalpostId = JournalpostId(journalpostId),
                journalført = nå,
                fornavn = "fornavn",
                etternavn = "etternavn",
                søknad = søknad(),
            )
        }

        journalfør("123")
        journalfør("456")

        dataSource.hentSøknad(mottattSøknad.id)?.journalpostId shouldBe JournalpostId("123")
    }

    @Test
    fun `tomt saksnummer gjør at søknaden ikke kan hentes til journalføring`() = withCleanDb { søknadRepo ->
        val mottattSøknad = genererMottattSøknadForTest(saksnummer = "")
        søknadRepo.lagre(mottattSøknad)

        shouldThrow<IllegalArgumentException> { søknadRepo.hentTilJournalføring(mottattSøknad.id) }
    }

    @Test
    fun `lagrer journalpostId som ren streng i databasen`() = withCleanDbAndDataSource { søknadRepo, dataSource ->
        val journalpostId = JournalpostId("123")
        val mottattSøknad = genererMottattSøknadForTest(
            opprettet = nå(fixedClock),
        ).copy(
            søknad = søknad(),
            fornavn = "fornavn",
            etternavn = "etternavn",
            journalført = nå(fixedClock),
            journalpostId = journalpostId,
        )

        søknadRepo.lagre(mottattSøknad)

        val lagretJournalpostId = sessionOf(dataSource).use {
            it.run(
                queryOf(
                    "select journalpostId from søknad where id = :id",
                    mapOf("id" to mottattSøknad.id.toString()),
                ).map { row ->
                    row.string("journalpostId")
                }.asSingle,
            )
        }

        lagretJournalpostId shouldBe journalpostId.toString()
    }

    @Test
    fun `oppdaterFnr bytter fødselsnummer på brukerens søknader og lar andre være i fred`() = withCleanDbAndDataSource { søknadRepo, dataSource ->
        val gammeltFnr = Fnr.random()
        val nyttFnr = Fnr.random()
        val urelatertFnr = Fnr.random()
        val søknad = genererMottattSøknadForTest(fnr = gammeltFnr.verdi)
        val annenBrukersSøknad = genererMottattSøknadForTest(fnr = urelatertFnr.verdi)
        søknadRepo.lagre(søknad)
        søknadRepo.lagre(annenBrukersSøknad)

        søknadRepo.oppdaterFnr(gammeltFnr = gammeltFnr, nyttFnr = nyttFnr)

        dataSource.hentSøknad(søknad.id)?.fnr shouldBe nyttFnr.verdi
        dataSource.hentSøknad(annenBrukersSøknad.id)?.fnr shouldBe urelatertFnr.verdi
    }

    @Nested
    inner class Duplikatsperre {
        private val januar = Periode(fra = LocalDate.of(2025, 1, 1), til = LocalDate.of(2025, 1, 31))
        private val svar = spørsmålsbesvarelser(tiltak = tiltak(aktivitetId = "aktivitet", periode = januar))

        private fun søknad(fnr: String, svar: SpørsmålsbesvarelserDTO = this.svar) =
            genererMottattSøknadForTest(fnr = fnr, søknadSpm = svar)

        @Test
        fun `henter tidligere søknader med svar for brukeren uansett eier`() = withCleanDbAndDataSource { søknadRepo, dataSource ->
            val fnr = nyttTestFødselsnummer()
            val tiltakspengesøknad = søknad(fnr = fnr)
            val arenasøknad = søknad(fnr = fnr, svar = svar.copy(tiltak = tiltak(aktivitetId = "arena", periode = januar)))
            søknadRepo.lagre(tiltakspengesøknad)
            søknadRepo.lagre(arenasøknad)
            dataSource.markerSomArenasøknad(arenasøknad.id)
            søknadRepo.lagre(søknad(fnr = nyttTestFødselsnummer()))

            søknadRepo.hentTidligereSøknader(fnr).sortedBy { it.aktivitetId } shouldBe listOf(
                TidligereSøknad(id = tiltakspengesøknad.id, mottatt = tiltakspengesøknad.opprettet, svar = tiltakspengesøknad.søknadSpm, behandlingsutfall = null),
                TidligereSøknad(id = arenasøknad.id, mottatt = arenasøknad.opprettet, svar = arenasøknad.søknadSpm, behandlingsutfall = null),
            )
        }

        @Test
        fun `henter bare de nyeste tidligere søknadene`() = withCleanDb { søknadRepo ->
            val fnr = nyttTestFødselsnummer()
            val eldst = genererMottattSøknadForTest(fnr = fnr, opprettet = LocalDateTime.of(2025, 1, 1, 12, 0))
            val nyest = genererMottattSøknadForTest(fnr = fnr, opprettet = LocalDateTime.of(2025, 1, 2, 12, 0))
            søknadRepo.lagre(nyest)
            søknadRepo.lagre(eldst)

            søknadRepo.hentTidligereSøknader(fnr, limit = 1).map { it.id } shouldBe listOf(nyest.id)
        }

        @Test
        fun `lagrer ikke en søknad med samme tiltak, periode og svar som en tidligere søknad`() = withCleanDb { søknadRepo ->
            val fnr = nyttTestFødselsnummer()
            val første = søknad(fnr = fnr)
            søknadRepo.lagreHvisIkkeDuplikat(første) shouldBe Unit.right()

            val resultat = søknadRepo.lagreHvisIkkeDuplikat(søknad(fnr = fnr))

            resultat.leftOrNull()?.id shouldBe første.id
            søknadRepo.hentTidligereSøknader(fnr).map { it.id } shouldBe listOf(første.id)
        }

        @Test
        fun `lagrer søknad med endrede svar, for et annet tiltak, en forlenget periode og en annen bruker`() = withCleanDb { søknadRepo ->
            val fnr = nyttTestFødselsnummer()
            søknadRepo.lagreHvisIkkeDuplikat(søknad(fnr = fnr)) shouldBe Unit.right()

            søknadRepo.lagreHvisIkkeDuplikat(søknad(fnr = fnr, svar = svar.copy(mottarAndreUtbetalinger = !svar.mottarAndreUtbetalinger))) shouldBe Unit.right()
            søknadRepo.lagreHvisIkkeDuplikat(søknad(fnr = fnr, svar = svar.copy(tiltak = tiltak(aktivitetId = "annen", periode = januar)))) shouldBe Unit.right()
            søknadRepo.lagreHvisIkkeDuplikat(
                søknad(fnr = fnr, svar = svar.copy(tiltak = tiltak(aktivitetId = "aktivitet", periode = januar.copy(til = LocalDate.of(2025, 2, 28))))),
            ) shouldBe Unit.right()
            søknadRepo.lagreHvisIkkeDuplikat(søknad(fnr = nyttTestFødselsnummer())) shouldBe Unit.right()
        }

        /** Dobbeltklikk og parallelle faner: låsen per fnr sørger for at bare én av flere samtidige like innsendinger lagres. */
        @Test
        fun `bare én av flere samtidige innsendinger av samme søknad lagres`() = withCleanDb { søknadRepo ->
            val fnr = nyttTestFødselsnummer()
            val antall = 5
            val start = CountDownLatch(1)
            val executor = Executors.newFixedThreadPool(antall)
            try {
                val resultater = (1..antall)
                    .map {
                        executor.submit<Boolean> {
                            start.await()
                            søknadRepo.lagreHvisIkkeDuplikat(søknad(fnr = fnr)).isRight()
                        }
                    }
                    .also { start.countDown() }
                    .map { it.get(30, TimeUnit.SECONDS) }

                resultater.count { it } shouldBe 1
                søknadRepo.hentTidligereSøknader(fnr).size shouldBe 1
            } finally {
                executor.shutdownNow()
            }
        }
    }

    @Nested
    inner class LagreBehandlingsutfall {
        private val innvilgelse = Behandlingsutfall(
            resultat = Behandlingsresultat.INNVILGELSE,
            vedtakId = "vedtak_1",
            tidspunkt = LocalDateTime.of(2025, 2, 1, 12, 0),
        )

        @Test
        fun `en ferdig behandlet søknad kan sendes inn på nytt med de samme svarene`() = withCleanDb { søknadRepo ->
            val fnr = nyttTestFødselsnummer()
            val søknad = genererMottattSøknadForTest(fnr = fnr)
            søknadRepo.lagre(søknad)

            søknadRepo.lagreBehandlingsutfall(søknad.id, innvilgelse) shouldBe Unit.right()

            søknadRepo.hentTidligereSøknader(fnr).single().behandlingsutfall shouldBe innvilgelse
            søknadRepo.lagreHvisIkkeDuplikat(genererMottattSøknadForTest(fnr = fnr, søknadSpm = søknad.søknadSpm)) shouldBe Unit.right()
        }

        @Test
        fun `et utfall fra et eldre vedtak overskriver ikke et nyere`() = withCleanDb { søknadRepo ->
            val fnr = nyttTestFødselsnummer()
            val søknad = genererMottattSøknadForTest(fnr = fnr)
            søknadRepo.lagre(søknad)
            val eldreAvslag = Behandlingsutfall(
                resultat = Behandlingsresultat.AVSLAG,
                vedtakId = "vedtak_0",
                tidspunkt = innvilgelse.tidspunkt.minusDays(1),
            )

            søknadRepo.lagreBehandlingsutfall(søknad.id, innvilgelse) shouldBe Unit.right()
            søknadRepo.lagreBehandlingsutfall(søknad.id, eldreAvslag) shouldBe Unit.right()

            søknadRepo.hentTidligereSøknader(fnr).single().behandlingsutfall shouldBe innvilgelse
        }

        @Test
        fun `et utfall fra et nyere vedtak overskriver et eldre`() = withCleanDb { søknadRepo ->
            val fnr = nyttTestFødselsnummer()
            val søknad = genererMottattSøknadForTest(fnr = fnr)
            søknadRepo.lagre(søknad)
            val nyereAvslag = Behandlingsutfall(
                resultat = Behandlingsresultat.AVSLAG,
                vedtakId = "vedtak_2",
                tidspunkt = innvilgelse.tidspunkt.plusDays(1),
            )

            søknadRepo.lagreBehandlingsutfall(søknad.id, innvilgelse) shouldBe Unit.right()
            søknadRepo.lagreBehandlingsutfall(søknad.id, nyereAvslag) shouldBe Unit.right()

            søknadRepo.hentTidligereSøknader(fnr).single().behandlingsutfall shouldBe nyereAvslag
        }

        @Test
        fun `et avbrudd uten vedtak lagres og leses tilbake`() = withCleanDb { søknadRepo ->
            val fnr = nyttTestFødselsnummer()
            val søknad = genererMottattSøknadForTest(fnr = fnr)
            søknadRepo.lagre(søknad)
            val avbrudd = Behandlingsutfall(
                resultat = Behandlingsresultat.AVBRUTT,
                tidspunkt = LocalDateTime.of(2025, 2, 1, 12, 0),
                vedtakId = null,
            )

            søknadRepo.lagreBehandlingsutfall(søknad.id, avbrudd) shouldBe Unit.right()

            søknadRepo.hentTidligereSøknader(fnr).single().behandlingsutfall shouldBe avbrudd
        }

        @Test
        fun `utfall for en søknad vi ikke har gir SøknadFinnesIkke`() = withCleanDb { søknadRepo ->
            søknadRepo.lagreBehandlingsutfall(SøknadId.random(), innvilgelse) shouldBe SøknadFinnesIkke.left()
        }
    }
}
