package no.nav.tiltakspenger.soknad.api.søknad.jobb

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.test.runTest
import no.nav.tiltakspenger.libs.common.CorrelationId
import no.nav.tiltakspenger.libs.common.JournalpostId
import no.nav.tiltakspenger.libs.common.fixedClock
import no.nav.tiltakspenger.libs.common.nå
import no.nav.tiltakspenger.libs.jobber.TaskResultat
import no.nav.tiltakspenger.soknad.api.journalføring.infra.http.JOURNALFORENDE_ENHET_AUTOMATISK_BEHANDLING
import no.nav.tiltakspenger.soknad.api.søknad.validering.søknad
import no.nav.tiltakspenger.soknad.api.testutils.TestApplicationContext
import no.nav.tiltakspenger.soknad.api.testutils.enkelPdf
import no.nav.tiltakspenger.soknad.api.testutils.søkerRespons
import no.nav.tiltakspenger.soknad.api.vedlegg.Vedlegg
import org.junit.jupiter.api.Test
import java.util.Base64

/**
 * Ende-til-ende for bakgrunnsjobbene: fra det som ligger i repoet, gjennom servicene og de ekte klientene, og ut på transporten.
 * Jobbene har ingen route, så dette er inngangen som tilsvarer en rute-test.
 */
class JournalførSøknadJobbTest {
    private val correlationId = CorrelationId.generate()
    private val saksnummer = "232323"

    @Test
    fun `kjør oppdaterer metrikk etter at batchen er prosessert`() = runTest {
        val tac = TestApplicationContext()
        tac.medSøknad(tpSøknad(saksnummer = saksnummer).copy(opprettet = nå(fixedClock).minusSeconds(120)))
        tac.pdlTransport.leggIKøStatus(500, "pdl er nede")

        tac.journalførSøknadJobb.kjør(correlationId) shouldBe TaskResultat.Feilet

        tac.meterRegistry.find("tpts.tiltakspenger.soknad.eldste.ujournalforte.alder.sekunder").gauge()?.value() shouldBe 120.0
    }

    @Test
    fun `kjør beholder jobbresultatet når metrikkoppdateringen feiler`() = runTest {
        val tac = TestApplicationContext()
        tac.søknadRepo.kastVedHentingAvAlderPåEldsteUjournalførteSøknad = IllegalStateException("databasefeil")

        tac.journalførSøknadJobb.kjør(correlationId) shouldBe TaskResultat.IngenArbeid
    }

    @Test
    fun `journalfør journalfører og ferdigstiller TP-søknad automatisk`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medSøknad(tpSøknad(saksnummer = saksnummer))
        tac.køJournalføringOk()

        tac.journalførSøknadJobb.kjør(correlationId) shouldBe TaskResultat.Ferdig

        val oppdatert = tac.søknadRepo.hentSøknad(søknad.id)!!
        oppdatert.fornavn shouldBe "Fornavn"
        oppdatert.etternavn shouldBe "Etternavn"
        oppdatert.journalpostId shouldBe JournalpostId("15")
        oppdatert.journalført shouldNotBe null

        val journalpostKall = tac.dokarkivTransport.mottatteKall.single()
        journalpostKall.uri.toString() shouldContain "forsoekFerdigstill=true"
        journalpostKall.bodyTekst shouldContain JOURNALFORENDE_ENHET_AUTOMATISK_BEHANDLING
        journalpostKall.bodyTekst shouldContain saksnummer
    }

    @Test
    fun `journalfør journalfører ikke arena-søknader uten saksnummer`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medArenasøknad(arenaSøknad())

        tac.journalførSøknadJobb.kjør(correlationId) shouldBe TaskResultat.IngenArbeid

        tac.søknadRepo.hentSøknad(søknad.id)?.journalført shouldBe null
        tac.dokarkivTransport.mottatteKall shouldBe emptyList()
    }

    @Test
    fun `journalfør arkiverer pdf-vedlegg uendret`() = runTest {
        val tac = TestApplicationContext()
        val pdf = enkelPdf(antallSider = 2)
        val vedlegg = Vedlegg(filnavn = "vedlegg.pdf", contentType = "application/pdf", dokument = pdf)
        val søknad = tac.medSøknad(tpSøknad(saksnummer = saksnummer, vedlegg = listOf(vedlegg)))
        tac.pdlTransport.leggIKøJson(søkerRespons())
        tac.pdfTransport.leggIKøBytes(enkelPdf(), contentType = "application/pdf")
        tac.dokarkivTransport.leggIKøJson("""{"journalpostId":"15","journalpostferdigstilt":true}""")

        tac.journalførSøknadJobb.kjør(correlationId)

        tac.søknadRepo.hentSøknad(søknad.id)?.journalført shouldNotBe null
        tac.pdfTransport.mottatteKall.map { it.uri.path } shouldBe listOf("/api/v1/genpdf/tpts/soknad")
        tac.dokarkivTransport.mottatteKall.single().bodyTekst shouldContain Base64.getEncoder().encodeToString(pdf)
    }

    @Test
    fun `tomt saksnummer stopper bare den ene søknaden`() = runTest {
        val tac = TestApplicationContext()
        // Tomt saksnummer passerer køens krav om at saksnummer ikke er null, men stoppes av lesemodellen.
        val ugyldig = tac.medSøknad(tpSøknad(saksnummer = ""))
        val gyldig = tac.medSøknad(tpSøknad(saksnummer = saksnummer))
        tac.køJournalføringOk()

        tac.journalførSøknadJobb.kjør(correlationId) shouldBe TaskResultat.Feilet

        tac.søknadRepo.hentSøknad(ugyldig.id)?.journalført shouldBe null
        tac.søknadRepo.hentSøknad(gyldig.id)?.journalført shouldNotBe null
    }

    @Test
    fun `journalfør hopper over søknaden når pdl-kallet feiler`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medSøknad(tpSøknad(saksnummer = saksnummer))
        tac.pdlTransport.leggIKøStatus(500, "pdl er nede")

        tac.journalførSøknadJobb.kjør(correlationId) shouldBe TaskResultat.Feilet

        tac.søknadRepo.hentSøknad(søknad.id)?.journalført shouldBe null
    }

    @Test
    fun `journalfør hopper over søknaden når pdf-genereringen feiler`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medSøknad(tpSøknad(saksnummer = saksnummer))
        tac.pdlTransport.leggIKøJson(søkerRespons())
        tac.pdfTransport.leggIKøStatus(500, "pdfgenrs er nede")

        tac.journalførSøknadJobb.kjør(correlationId)

        tac.søknadRepo.hentSøknad(søknad.id)?.journalført shouldBe null
        tac.dokarkivTransport.mottatteKall shouldBe emptyList()
    }

    @Test
    fun `journalfør hopper over søknaden når vedleggskonverteringen feiler`() = runTest {
        val tac = TestApplicationContext()
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val vedlegg = Vedlegg(filnavn = "bilde.png", contentType = "image/png", dokument = png)
        val søknad = tac.medSøknad(tpSøknad(saksnummer = saksnummer, vedlegg = listOf(vedlegg)))
        tac.pdlTransport.leggIKøJson(søkerRespons())
        tac.pdfTransport.leggIKøBytes(enkelPdf(), contentType = "application/pdf")
        tac.pdfTransport.leggIKøStatus(500, "pdfgenrs er nede")

        tac.journalførSøknadJobb.kjør(correlationId)

        tac.søknadRepo.hentSøknad(søknad.id)?.journalført shouldBe null
    }

    @Test
    fun `journalfør hopper over søknaden når vedlegget har et filformat vi ikke kan konvertere`() = runTest {
        val tac = TestApplicationContext()
        val vedlegg = Vedlegg(filnavn = "vedlegg.txt", contentType = "text/plain", dokument = "ikke en pdf".toByteArray())
        val søknad = tac.medSøknad(tpSøknad(saksnummer = saksnummer, vedlegg = listOf(vedlegg)))
        tac.pdlTransport.leggIKøJson(søkerRespons())
        tac.pdfTransport.leggIKøBytes(enkelPdf(), contentType = "application/pdf")

        tac.journalførSøknadJobb.kjør(correlationId)

        tac.søknadRepo.hentSøknad(søknad.id)?.journalført shouldBe null
        tac.dokarkivTransport.mottatteKall shouldBe emptyList()
    }

    @Test
    fun `journalfør hopper over søknaden når journalføringen feiler`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medSøknad(tpSøknad(saksnummer = saksnummer))
        tac.pdlTransport.leggIKøJson(søkerRespons())
        tac.pdfTransport.leggIKøBytes(enkelPdf(), contentType = "application/pdf")
        tac.dokarkivTransport.leggIKøStatusForAlleForsøk(500, "dokarkiv er nede")

        tac.journalførSøknadJobb.kjør(correlationId) shouldBe TaskResultat.Feilet

        tac.søknadRepo.hentSøknad(søknad.id)?.journalført shouldBe null
    }

    @Test
    fun `journalfør hopper over søknaden når journalposten ikke ble ferdigstilt`() = runTest {
        val tac = TestApplicationContext()
        val søknad = tac.medSøknad(tpSøknad(saksnummer = saksnummer))
        tac.køJournalføringOk(journalpostferdigstilt = false)

        tac.journalførSøknadJobb.kjør(correlationId)

        tac.søknadRepo.hentSøknad(søknad.id)?.journalført shouldBe null
    }
}
