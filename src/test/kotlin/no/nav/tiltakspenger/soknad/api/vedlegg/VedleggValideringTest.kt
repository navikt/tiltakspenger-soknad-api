package no.nav.tiltakspenger.soknad.api.vedlegg

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import no.nav.tiltakspenger.soknad.api.util.Detect
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.validering.erLesbarPdf
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

/**
 * Selve avvisningen er verifisert ende-til-ende i `SøknadRoutesTest`.
 * Her dekkes kantene rundt grenseverdiene, som er dyre å sende gjennom en ekte multipart-request.
 */
class VedleggValideringTest {

    // ---- Størrelse og antall ----

    @Test
    fun `vedlegg på nøyaktig maks filstørrelse er gyldig`() {
        listOf(bildeVedlegg(MAKS_FILSTØRRELSE_BYTES)).validerVedlegg(::erLesbarPdf, gyldigeDimensjoner).isRight() shouldBe true
    }

    @Test
    fun `ett byte over maks filstørrelse avvises`() {
        val feil = listOf(bildeVedlegg(MAKS_FILSTØRRELSE_BYTES + 1)).validerVedlegg(::erLesbarPdf, gyldigeDimensjoner).leftOrNull()!!

        feil.single() shouldBe VedleggValideringsfeil.ForStortVedlegg(antall = 1)
    }

    @Test
    fun `maks antall vedlegg er gyldig`() {
        List(MAKS_ANTALL_VEDLEGG) { bildeVedlegg(størrelse = 1) }.validerVedlegg(::erLesbarPdf, gyldigeDimensjoner).isRight() shouldBe true
    }

    @Test
    fun `ett vedlegg over maks antall avvises`() {
        val feil = List(MAKS_ANTALL_VEDLEGG + 1) { bildeVedlegg(størrelse = 1) }.validerVedlegg(::erLesbarPdf, gyldigeDimensjoner).leftOrNull()!!

        feil.single() shouldBe VedleggValideringsfeil.ForMangeVedlegg(antall = MAKS_ANTALL_VEDLEGG + 1)
    }

    @Test
    fun `vedlegg som til sammen treffer totalgrensen nøyaktig er gyldig`() {
        // Fem vedlegg på maks filstørrelse er nøyaktig totalgrensen.
        List(5) { bildeVedlegg(MAKS_FILSTØRRELSE_BYTES) }.validerVedlegg(::erLesbarPdf, gyldigeDimensjoner).isRight() shouldBe true
    }

    @Test
    fun `vedlegg som til sammen er ett byte over totalgrensen avvises, selv om hvert enkelt er innenfor`() {
        // Alle seks er lovlige hver for seg og antallet er under grensen; det er kun summen som sprekker.
        val vedlegg = List(5) { bildeVedlegg(MAKS_FILSTØRRELSE_BYTES) } + bildeVedlegg(størrelse = 1)

        val feil = vedlegg.validerVedlegg(::erLesbarPdf, gyldigeDimensjoner).leftOrNull()!!

        feil.single() shouldBe VedleggValideringsfeil.ForStorSamletStørrelse(samletStørrelse = MAKS_TOTAL_FILSTØRRELSE_BYTES + 1L)
    }

    @Test
    fun `alle bruddene rapporteres samtidig, ikke bare det første`() {
        val vedlegg = List(MAKS_ANTALL_VEDLEGG + 1) { bildeVedlegg(MAKS_FILSTØRRELSE_BYTES + 1) }

        val feil = vedlegg.validerVedlegg(::erLesbarPdf, gyldigeDimensjoner).leftOrNull()!!

        feil shouldHaveSize 3
    }

    @Test
    fun `søknad uten vedlegg er gyldig`() {
        emptyList<Vedlegg>().validerVedlegg(::erLesbarPdf, gyldigeDimensjoner).isRight() shouldBe true
    }

    // ---- Lesbar PDF ----

    @Test
    fun `en vanlig pdf på flere sider er gyldig`() {
        listOf(pdfVedlegg(antallSider = 3)).validerVedlegg(::erLesbarPdf, gyldigeDimensjoner).isRight() shouldBe true
    }

    /**
     * En avkortet eller ødelagt pdf passerer magic byte-sjekken i [Detect], men pdfbox klarer ikke å lese den.
     * Uten denne grenen dukket feilen først opp i journalføringsjobben, lenge etter at brukeren hadde fått kvittering.
     */
    @Test
    fun `korrupt pdf avvises i stedet for å kaste`() {
        val vedlegg = listOf(vedlegg("%PDF-1.4\nikke en ekte pdf".toByteArray(), Detect.APPLICATON_PDF))

        val feil = vedlegg.validerVedlegg(::erLesbarPdf, gyldigeDimensjoner).leftOrNull()!!

        feil.single().shouldBeInstanceOf<VedleggValideringsfeil.PdfKunneIkkeLeses>()
    }

    @Test
    fun `bildevedlegg forsøkes ikke lest som pdf`() {
        // Ville gitt PdfKunneIkkeLeses hvis vi parset alt som pdf.
        listOf(bildeVedlegg(størrelse = 100)).validerVedlegg(::erLesbarPdf, gyldigeDimensjoner).isRight() shouldBe true
    }

    @Test
    fun `en for stor pdf leses ikke, selv om den er ugyldig`() {
        // Vi skal ikke la pdfbox røre en fil vi allerede har bestemt oss for å avvise.
        val vedlegg = listOf(vedlegg(ByteArray(MAKS_FILSTØRRELSE_BYTES + 1), Detect.APPLICATON_PDF))

        val feil = vedlegg.validerVedlegg(::erLesbarPdf, gyldigeDimensjoner).leftOrNull()!!

        feil.single().shouldBeInstanceOf<VedleggValideringsfeil.ForStortVedlegg>()
    }

    // ---- Bildedimensjoner ----

    @Test
    fun `png og jpeg innenfor og eksakt på dimensjons- og pikselgrensene er gyldige`() {
        val png = bildeVedlegg(størrelse = 100, contentType = Detect.IMAGE_PNG, filnavn = "bilde.png")
        val jpeg = bildeVedlegg(størrelse = 100, contentType = Detect.IMAGE_JPEG, filnavn = "bilde.jpg")

        listOf(png, jpeg).validerVedlegg(::erLesbarPdf) { 1_000 to 1_000 }.isRight() shouldBe true
        listOf(png).validerVedlegg(::erLesbarPdf) { MAKS_BILDE_BREDDE_ELLER_HØYDE_PIKSLER to 1 }.isRight() shouldBe true
        listOf(jpeg).validerVedlegg(::erLesbarPdf) { 1 to MAKS_BILDE_BREDDE_ELLER_HØYDE_PIKSLER }.isRight() shouldBe true
        listOf(png).validerVedlegg(::erLesbarPdf) { 10_000 to 5_000 }.isRight() shouldBe true
        listOf(jpeg).validerVedlegg(::erLesbarPdf) { 5_000 to 10_000 }.isRight() shouldBe true
    }

    @Test
    fun `bilde med bredde over maksgrense avvises`() {
        val feil = listOf(bildeVedlegg(størrelse = 100, contentType = Detect.IMAGE_PNG))
            .validerVedlegg(::erLesbarPdf) { (MAKS_BILDE_BREDDE_ELLER_HØYDE_PIKSLER + 1) to 1 }
            .leftOrNull()!!

        feil.single() shouldBe VedleggValideringsfeil.ForStortBilde
    }

    @Test
    fun `bilde med høyde over maksgrense avvises`() {
        val feil = listOf(bildeVedlegg(størrelse = 100, contentType = Detect.IMAGE_JPEG, filnavn = "bilde.jpg"))
            .validerVedlegg(::erLesbarPdf) { 1 to (MAKS_BILDE_BREDDE_ELLER_HØYDE_PIKSLER + 1) }
            .leftOrNull()!!

        feil.single() shouldBe VedleggValideringsfeil.ForStortBilde
    }

    @Test
    fun `bilde med flere piksler enn maksgrensen avvises selv om bredde og høyde er innenfor`() {
        val feil = listOf(bildeVedlegg(størrelse = 100, contentType = Detect.IMAGE_PNG))
            .validerVedlegg(::erLesbarPdf) { 10_000 to 5_001 }
            .leftOrNull()!!

        feil.single() shouldBe VedleggValideringsfeil.ForStortBilde
    }

    @Test
    fun `pikselberegning bruker Long og beskytter mot Int-overflow`() {
        // 50 000 * 50 000 overflower 32-bits Int til et negativt tall, men er 2,5 milliarder som Long.
        val feil = listOf(bildeVedlegg(størrelse = 100, contentType = Detect.IMAGE_PNG))
            .validerVedlegg(::erLesbarPdf) { 50_000 to 50_000 }
            .leftOrNull()!!

        feil.single() shouldBe VedleggValideringsfeil.ForStortBilde
    }

    @Test
    fun `uleselig bildeheader avvises`() {
        val feil = listOf(bildeVedlegg(størrelse = 100, contentType = Detect.IMAGE_JPEG, filnavn = "bilde.jpg"))
            .validerVedlegg(::erLesbarPdf) { null }
            .leftOrNull()!!

        feil.single() shouldBe VedleggValideringsfeil.BildeKunneIkkeLeses
    }

    @Test
    fun `et for stort bilde leses ikke av bildeleseren`() {
        var bildeleserKalt = false
        val vedlegg = listOf(bildeVedlegg(størrelse = MAKS_FILSTØRRELSE_BYTES + 1))

        val feil = vedlegg.validerVedlegg(::erLesbarPdf) {
            bildeleserKalt = true
            null
        }.leftOrNull()!!

        feil.single().shouldBeInstanceOf<VedleggValideringsfeil.ForStortVedlegg>()
        bildeleserKalt shouldBe false
    }

    // ---- Testdata ----

    private val gyldigeDimensjoner: (ByteArray) -> Pair<Int, Int>? = { 100 to 100 }

    private fun vedlegg(dokument: ByteArray, contentType: String, filnavn: String = "vedlegg.pdf") =
        Vedlegg(filnavn = filnavn, contentType = contentType, dokument = dokument)

    private fun bildeVedlegg(
        størrelse: Int,
        contentType: String = Detect.IMAGE_PNG,
        filnavn: String = "bilde.png",
    ) = vedlegg(ByteArray(størrelse), contentType, filnavn)

    private fun pdfVedlegg(antallSider: Int): Vedlegg =
        vedlegg(pdf(antallSider), Detect.APPLICATON_PDF)

    private fun pdf(antallSider: Int): ByteArray =
        PDDocument().use { dokument ->
            repeat(antallSider) { dokument.addPage(PDPage()) }
            val baos = ByteArrayOutputStream()
            dokument.save(baos)
            baos.toByteArray()
        }
}
