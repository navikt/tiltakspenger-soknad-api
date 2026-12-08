package no.nav.tiltakspenger.soknad.api.soknad.jobb

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.test.runTest
import no.nav.tiltakspenger.libs.common.CorrelationId
import no.nav.tiltakspenger.libs.common.JournalpostId
import no.nav.tiltakspenger.libs.common.fixedClock
import no.nav.tiltakspenger.libs.common.nå
import no.nav.tiltakspenger.libs.jobber.TaskResultat
import no.nav.tiltakspenger.soknad.api.soknad.validering.søknad
import no.nav.tiltakspenger.soknad.api.testutils.TestApplicationContext
import org.junit.jupiter.api.Test

/**
 * Ende-til-ende for bakgrunnsjobbene: fra det som ligger i repoet, gjennom servicene og de ekte klientene, og ut på transporten.
 * Jobbene har ingen route, så dette er inngangen som tilsvarer en rute-test.
 */
class SendSøknadTilSaksbehandlingJobbTest {
    private val correlationId = CorrelationId.generate()
    private val saksnummer = "232323"

    @Test
    fun `send sender TP-søknad videre`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medSøknad(journalførtTpSøknad(saksnummer))
        tac.saksbehandlingApiTransport.leggIKøTomRespons(statusCode = 200)

        tac.sendSøknadTilSaksbehandlingJobb.kjør(correlationId) shouldBe TaskResultat.Ferdig

        tac.søknadRepo.hentSøknad(søknad.id)?.sendtTilVedtak shouldNotBe null
        val kall = tac.saksbehandlingApiTransport.mottatteKall.single()
        kall.uri.toString() shouldBe "http://saksbehandling.test/soknad"
        kall.bodyTekst shouldContain saksnummer
        kall.bodyTekst shouldContain "15"
    }

    @Test
    fun `send hopper over søknaden når sendingen feiler`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medSøknad(journalførtTpSøknad(saksnummer))
        tac.saksbehandlingApiTransport.leggIKøStatusForAlleForsøk(500, "saksbehandling-api er nede")

        tac.sendSøknadTilSaksbehandlingJobb.kjør(correlationId) shouldBe TaskResultat.Feilet

        tac.søknadRepo.hentSøknad(søknad.id)?.sendtTilVedtak shouldBe null
    }

    @Test
    fun `send sender ikke arena-søknader`() = runTest {
        val tac = TestApplicationContext()
        val opprettet = nå(fixedClock)
        val søknad = tac.medArenasøknad(
            arenaSøknad().copy(
                søknad = søknad(),
                journalpostId = JournalpostId("15"),
                journalført = opprettet,
            ),
        )

        tac.sendSøknadTilSaksbehandlingJobb.kjør(correlationId)

        tac.søknadRepo.hentSøknad(søknad.id)?.sendtTilVedtak shouldBe null
        tac.saksbehandlingApiTransport.mottatteKall shouldBe emptyList()
    }

    @Test
    fun `send for én søknad gir feil uten å kaste når lagringen feiler`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medSøknad(journalførtTpSøknad(saksnummer))
        tac.saksbehandlingApiTransport.leggIKøTomRespons(statusCode = 200)
        tac.søknadRepo.kastVedOppdatering = RuntimeException("databasen er nede")

        tac.sendSøknadTilSaksbehandlingJobb.send(søknad.id, correlationId) shouldBe TaskResultat.Feilet

        tac.søknadRepo.hentSøknad(søknad.id)?.sendtTilVedtak shouldBe null
    }

    @Test
    fun `send for en søknad som allerede er sendt gjør ingenting`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medSøknad(journalførtTpSøknad(saksnummer).copy(sendtTilVedtak = nå(fixedClock)))

        tac.sendSøknadTilSaksbehandlingJobb.send(søknad.id, correlationId) shouldBe TaskResultat.IngenArbeid

        tac.saksbehandlingApiTransport.mottatteKall shouldBe emptyList()
    }
}
