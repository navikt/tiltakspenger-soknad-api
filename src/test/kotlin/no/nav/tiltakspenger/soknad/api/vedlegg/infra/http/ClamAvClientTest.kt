package no.nav.tiltakspenger.soknad.api.vedlegg.infra.http

import arrow.core.nonEmptyListOf
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.test.runTest
import no.nav.tiltakspenger.libs.common.fixedClock
import no.nav.tiltakspenger.libs.common.getOrFail
import no.nav.tiltakspenger.libs.common.withWireMockServer
import no.nav.tiltakspenger.libs.httpklient.HttpKlientError
import no.nav.tiltakspenger.libs.httpklient.infra.transport.FakeHttpTransport
import no.nav.tiltakspenger.soknad.api.vedlegg.Vedlegg
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.http.AvSjekkResultat
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.http.ClamAvClient
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.http.Status
import org.junit.jupiter.api.Test

class ClamAvClientTest {
    private val pdfVedlegg = Vedlegg(filnavn = "søknad.pdf", contentType = "application/pdf", dokument = byteArrayOf(0x25, 0x50, 0x44, 0x46))
    private val pngVedlegg = Vedlegg(filnavn = "bilde.png", contentType = "image/png", dokument = byteArrayOf(0x89.toByte(), 0x50, 0xFF.toByte()))

    @Test
    fun `skanner vedlegg med default HttpKlient-oppsett`() {
        withWireMockServer { wiremock ->
            wiremock.stubFor(
                post(urlEqualTo("/scan")).willReturn(
                    aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""[{"filename":"0","result":"OK"}]"""),
                ),
            )

            runTest {
                val resultat = ClamAvClient(avEndpoint = "${wiremock.baseUrl()}/scan", clock = fixedClock)
                    .scan(nonEmptyListOf(pdfVedlegg))
                    .getOrFail()

                // ClamAV ekkoer filnavnet vi sendte, og det er indeksen.
                resultat shouldBe listOf(AvSjekkResultat(filnavn = "0", resultat = Status.OK))
                // At WireMock klarer å parse delen, beviser at multipart-framingen er gyldig for en ekte server.
                val mottattDel = wiremock.findAll(postRequestedFor(urlEqualTo("/scan"))).single().parts!!.single()
                mottattDel.name shouldBe "file0"
                mottattDel.body.asBytes().toList() shouldBe pdfVedlegg.dokument.toList()
            }
        }
    }

    @Test
    fun `hvert vedlegg blir sin egen multipart-del med indeksen som filnavn og content-type`() = runTest {
        val transport = FakeHttpTransport()
        transport.leggIKøJson(
            """[{"filename":"0","result":"OK"},{"filename":"1","result":"FOUND"}]""",
        )

        val resultat = ClamAvClient(avEndpoint = "http://clamav/scan", clock = fixedClock, transport = transport)
            .scan(nonEmptyListOf(pdfVedlegg, pngVedlegg))
            .getOrFail()

        resultat shouldBe listOf(
            AvSjekkResultat(filnavn = "0", resultat = Status.OK),
            AvSjekkResultat(filnavn = "1", resultat = Status.FOUND),
        )

        val kall = transport.mottatteKall.single()
        kall.metode shouldBe "POST"
        kall.uri.toString() shouldBe "http://clamav/scan"
        kall.request.headers().firstValue("Content-Type").get() shouldContain "multipart/form-data; boundary="
        // ClamAV er en plattformtjeneste uten autentisering.
        kall.request.headers().firstValue("Authorization").isPresent shouldBe false

        val body = String(kall.bodyBytes, Charsets.UTF_8)
        // Brukerens filnavn skal ikke til ClamAV.
        body.contains("søknad.pdf") shouldBe false
        body shouldContain """name="file0"; filename="0""""
        body shouldContain "Content-Type: application/pdf"
        body shouldContain """name="file1"; filename="1""""
        body shouldContain "Content-Type: image/png"
    }

    @Test
    fun `to vedlegg med samme filnavn får ulike filnavn på wire, slik at begge blir skannet`() = runTest {
        // Med brukerens filnavn ville ClamAV nøklet begge delene på "cv.pdf", returnert ett resultat, og latt det ene vedlegget gå uskannet.
        // MultipartDeler avviser dessuten duplikate filnavn, så kallet ville aldri kommet ut i det hele tatt.
        val transport = FakeHttpTransport()
        transport.leggIKøJson("""[{"filename":"0","result":"OK"},{"filename":"1","result":"FOUND"}]""")

        val førsteCv = Vedlegg(filnavn = "cv.pdf", contentType = "application/pdf", dokument = byteArrayOf(1))
        val andreCv = Vedlegg(filnavn = "cv.pdf", contentType = "application/pdf", dokument = byteArrayOf(2))

        val resultat = ClamAvClient(avEndpoint = "http://clamav/scan", clock = fixedClock, transport = transport)
            .scan(nonEmptyListOf(førsteCv, andreCv))
            .getOrFail()

        resultat shouldBe listOf(
            AvSjekkResultat(filnavn = "0", resultat = Status.OK),
            AvSjekkResultat(filnavn = "1", resultat = Status.FOUND),
        )

        val body = String(transport.mottatteKall.single().bodyBytes, Charsets.UTF_8)
        body shouldContain """name="file0"; filename="0""""
        body shouldContain """name="file1"; filename="1""""
    }

    @Test
    fun `fil som ikke ble skannet kommer tilbake som ERROR, og ukjente felt velter ikke deserialiseringen`() = runTest {
        val transport = FakeHttpTransport()
        transport.leggIKøJson("""[{"filename":"0","result":"ERROR","virus":"","error":"clamd lukket forbindelsen"}]""")

        val resultat = ClamAvClient(avEndpoint = "http://clamav/scan", clock = fixedClock, transport = transport)
            .scan(nonEmptyListOf(pdfVedlegg))
            .getOrFail()

        resultat shouldBe listOf(AvSjekkResultat(filnavn = "0", resultat = Status.ERROR))
    }

    @Test
    fun `feilstatus fra clamav gir Left`() = runTest {
        // Slik svarer v2 når én eller flere filer ikke ble skannet.
        val transport = FakeHttpTransport()
        transport.leggIKøStatus(503, body = """[{"filename":"0","result":"ERROR","virus":"","error":"timeout"}]""")

        val feil = ClamAvClient(avEndpoint = "http://clamav/scan", clock = fixedClock, transport = transport)
            .scan(nonEmptyListOf(pdfVedlegg))
            .leftOrNull()!!

        feil.shouldBeInstanceOf<HttpKlientError.UventetStatus>().statusCode shouldBe 503
    }

    @Test
    fun `retryer ikke, som før migreringen`() = runTest {
        val transport = FakeHttpTransport()
        transport.leggIKøStatus(503, body = "clamav er nede")

        ClamAvClient(avEndpoint = "http://clamav/scan", clock = fixedClock, transport = transport).scan(nonEmptyListOf(pdfVedlegg))

        transport.mottatteKall.size shouldBe 1
    }
}
