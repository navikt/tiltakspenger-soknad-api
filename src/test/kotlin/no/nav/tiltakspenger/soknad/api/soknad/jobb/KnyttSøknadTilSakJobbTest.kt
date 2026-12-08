package no.nav.tiltakspenger.soknad.api.soknad.jobb

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import no.nav.tiltakspenger.libs.common.CorrelationId
import no.nav.tiltakspenger.libs.jobber.TaskResultat
import no.nav.tiltakspenger.soknad.api.soknad.validering.søknad
import no.nav.tiltakspenger.soknad.api.testutils.TestApplicationContext
import org.junit.jupiter.api.Test

/**
 * Ende-til-ende for bakgrunnsjobbene: fra det som ligger i repoet, gjennom servicene og de ekte klientene, og ut på transporten.
 * Jobbene har ingen route, så dette er inngangen som tilsvarer en rute-test.
 */
class KnyttSøknadTilSakJobbTest {
    private val correlationId = CorrelationId.generate()
    private val saksnummer = "232323"

    @Test
    fun `knyttTilSak henter og lagrer saksnummer for TP-søknad`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medSøknad(tpSøknad(saksnummer = null))
        tac.saksbehandlingApiTransport.leggIKøJson("""{"saksnummer":"$saksnummer"}""")

        tac.knyttSøknadTilSakJobb.kjør(correlationId) shouldBe TaskResultat.Ferdig

        tac.søknadRepo.hentSøknad(søknad.id)?.saksnummer shouldBe saksnummer
        tac.saksbehandlingApiTransport.mottatteKall.single().uri.toString() shouldBe "http://saksbehandling.test/saksnummer"
    }

    @Test
    fun `knyttTilSak rører ikke arena-søknader`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medArenasøknad(arenaSøknad())

        tac.knyttSøknadTilSakJobb.kjør(correlationId) shouldBe TaskResultat.IngenArbeid

        tac.søknadRepo.hentSøknad(søknad.id)?.saksnummer shouldBe null
        tac.saksbehandlingApiTransport.mottatteKall shouldBe emptyList()
    }

    @Test
    fun `knyttTilSak hopper over søknaden når kallet feiler`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medSøknad(tpSøknad(saksnummer = null))
        tac.saksbehandlingApiTransport.leggIKøStatusForAlleForsøk(500, "saksbehandling-api er nede")

        tac.knyttSøknadTilSakJobb.kjør(correlationId) shouldBe TaskResultat.Feilet

        tac.søknadRepo.hentSøknad(søknad.id)?.saksnummer shouldBe null
    }

    @Test
    fun `knyttTilSak for én søknad gir feil uten å kaste når lagringen feiler`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medSøknad(tpSøknad(saksnummer = null))
        tac.saksbehandlingApiTransport.leggIKøJson("""{"saksnummer":"$saksnummer"}""")
        tac.søknadRepo.kastVedOppdatering = RuntimeException("databasen er nede")

        tac.knyttSøknadTilSakJobb.knyttTilSak(søknad.id, correlationId) shouldBe TaskResultat.Feilet

        tac.søknadRepo.hentSøknad(søknad.id)?.saksnummer shouldBe null
    }
}
