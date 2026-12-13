package no.nav.tiltakspenger.soknad.api.repository

import io.kotest.matchers.shouldBe
import no.nav.tiltakspenger.libs.common.JournalpostId
import no.nav.tiltakspenger.libs.common.fixedClock
import no.nav.tiltakspenger.libs.common.nå
import no.nav.tiltakspenger.soknad.api.infra.db.IsolatedDatabaseTest
import no.nav.tiltakspenger.soknad.api.infra.db.testDatabaseManager
import no.nav.tiltakspenger.soknad.api.søknad.MottattSøknad
import no.nav.tiltakspenger.soknad.api.søknad.infra.repo.SøknadPostgresRepo
import no.nav.tiltakspenger.soknad.api.søknad.validering.søknad
import no.nav.tiltakspenger.soknad.api.util.genererMottattSøknadForTest
import org.junit.jupiter.api.Test

/**
 * Dekker køspørringene til de tre jobbene mot ekte Postgres.
 * Hver test lagrer 101 søknader som skal i køen og noen som ikke skal det, og sjekker at køen gir de 100 eldste i rekkefølge.
 * Testene kjører isolert, fordi køspørringene leser hele tabellen.
 */
class SøknadJobbkøAggregatTest {
    private val start = nå(fixedClock)

    private fun lagSøknad(nummer: Long, saksnummer: String? = "12345") =
        genererMottattSøknadForTest(opprettet = start.plusMinutes(nummer), saksnummer = saksnummer, vedlegg = emptyList())

    private fun MottattSøknad.journalført() = copy(
        søknad = søknad(),
        journalført = opprettet,
        journalpostId = JournalpostId("123"),
    )

    // Aggregert spørring på tvers av saker.
    @Test
    @IsolatedDatabaseTest
    fun `saksnummerkøen gir de 100 eldste søknadene uten saksnummer`() = testDatabaseManager.withMigratedDb(runIsolated = true) { dataSource ->
        val søknadRepo = SøknadPostgresRepo(dataSource)
        val iKøen = (1L..101L).map { lagSøknad(it, saksnummer = null) }
        // Lagres i omvendt rekkefølge, slik at sorteringen må komme fra spørringen.
        iKøen.reversed().forEach { søknadRepo.lagre(it) }
        søknadRepo.lagre(lagSøknad(0))
        val arenasøknad = lagSøknad(0, saksnummer = null)
        søknadRepo.lagre(arenasøknad)
        dataSource.markerSomArenasøknad(arenasøknad.id)

        søknadRepo.hentIderUtenSaksnummer() shouldBe iKøen.take(100).map(MottattSøknad::id)
    }

    // Aggregert spørring på tvers av saker.
    @Test
    @IsolatedDatabaseTest
    fun `journalføringskøen gir de 100 eldste søknadene som er klare for journalføring`() = testDatabaseManager.withMigratedDb(runIsolated = true) { dataSource ->
        val søknadRepo = SøknadPostgresRepo(dataSource)
        val iKøen = (1L..101L).map { lagSøknad(it) }
        iKøen.reversed().forEach { søknadRepo.lagre(it) }
        val arenasøknad = lagSøknad(0, saksnummer = null)
        søknadRepo.lagre(arenasøknad)
        dataSource.markerSomArenasøknad(arenasøknad.id)
        søknadRepo.lagre(lagSøknad(0, saksnummer = null))
        søknadRepo.lagre(lagSøknad(0).journalført())

        søknadRepo.hentIderTilJournalføring() shouldBe iKøen.take(100).map(MottattSøknad::id)
    }

    // Aggregert spørring på tvers av saker.
    @Test
    @IsolatedDatabaseTest
    fun `alderPåEldsteUjournalførteSøknadSekunder gir 0 når køen er tom og alder på eldste ellers`() =
        testDatabaseManager.withMigratedDb(runIsolated = true) { dataSource ->
            val søknadRepo = SøknadPostgresRepo(dataSource)
            val nå = start.plusMinutes(30)

            søknadRepo.alderPåEldsteUjournalførteSøknadSekunder(nå) shouldBe 0.0

            søknadRepo.lagre(lagSøknad(0, saksnummer = null))
            søknadRepo.lagre(lagSøknad(1).journalført())
            søknadRepo.alderPåEldsteUjournalførteSøknadSekunder(nå) shouldBe 0.0

            søknadRepo.lagre(lagSøknad(20))
            søknadRepo.lagre(lagSøknad(10))
            søknadRepo.alderPåEldsteUjournalførteSøknadSekunder(nå) shouldBe 1200.0
            søknadRepo.alderPåEldsteUjournalførteSøknadSekunder(start.minusSeconds(1)) shouldBe 0.0
        }

    // Aggregert spørring på tvers av saker.
    @Test
    @IsolatedDatabaseTest
    fun `sendekøen gir de 100 eldste journalførte søknadene som ikke er sendt`() = testDatabaseManager.withMigratedDb(runIsolated = true) { dataSource ->
        val søknadRepo = SøknadPostgresRepo(dataSource)
        val iKøen = (1L..101L).map { lagSøknad(it).journalført() }
        iKøen.reversed().forEach { søknadRepo.lagre(it) }
        søknadRepo.lagre(lagSøknad(0))
        søknadRepo.lagre(lagSøknad(0).journalført().copy(sendtTilVedtak = start))
        val arenasøknad = lagSøknad(0).journalført()
        søknadRepo.lagre(arenasøknad)
        dataSource.markerSomArenasøknad(arenasøknad.id)

        søknadRepo.hentIderTilSaksbehandling() shouldBe iKøen.take(100).map(MottattSøknad::id)
    }
}
