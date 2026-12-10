package no.nav.tiltakspenger.soknad.api.soknad.infra.routes

import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotBeBlank
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.http.ContentDisposition
import io.ktor.http.HeaderValueParam
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.append
import io.ktor.http.content.MultiPartData
import io.ktor.http.content.PartData
import io.ktor.utils.io.jvm.nio.toByteReadChannel
import kotlinx.coroutines.runBlocking
import kotlinx.io.Buffer
import kotlinx.io.asByteChannel
import no.nav.tiltakspenger.libs.common.fixedClock
import no.nav.tiltakspenger.soknad.api.soknad.Introduksjonsprogram
import no.nav.tiltakspenger.soknad.api.soknad.Periode
import no.nav.tiltakspenger.soknad.api.soknad.validering.spørsmålsbesvarelser
import no.nav.tiltakspenger.soknad.api.soknad.validering.toJsonString
import no.nav.tiltakspenger.soknad.api.testutils.enkelPdf
import no.nav.tiltakspenger.soknad.api.testutils.nyttTestFødselsnummer
import no.nav.tiltakspenger.soknad.api.util.Detect
import org.junit.jupiter.api.Test
import java.time.LocalDate

class SoknadRequestMapperTest {
    private val gyldigSpørsmålsbesvarelser = spørsmålsbesvarelser()

    class MockMultiPartData(private val partDataList: MutableList<PartData>) : MultiPartData {
        override suspend fun readPart(): PartData? {
            return if (partDataList.isNotEmpty()) partDataList.removeLast() else null
        }
    }

    @Test
    fun `taInnSøknadSomMultipart leser inn MultiPartData med gyldig søknad to vedlegg`() {
        val buffer1 = Buffer().apply { write(enkelPdf()) }
        val buffer2 = Buffer().apply { write(enkelPdf()) }

        val mockMultiPartData = MockMultiPartData(
            mutableListOf(
                PartData.FormItem(
                    gyldigSpørsmålsbesvarelser.toJsonString(),
                    {},
                    Headers.build {
                        append(HttpHeaders.ContentType, "application/json")
                        append(
                            HttpHeaders.ContentDisposition,
                            ContentDisposition("søknad", listOf(HeaderValueParam("name", "søknad"))),
                        )
                    },
                ),
                PartData.FileItem(
                    { buffer1.asByteChannel().toByteReadChannel() },
                    { buffer1.close() },
                    Headers.build {
                        append(HttpHeaders.ContentType, "application/pdf")
                        append(
                            HttpHeaders.ContentDisposition,
                            ContentDisposition("vedlegg", listOf(HeaderValueParam("name", "vedlegg"))),
                        )
                    },
                ),
                PartData.FileItem(
                    { buffer2.asByteChannel().toByteReadChannel() },
                    { buffer2.close() },
                    Headers.build {
                        append(HttpHeaders.ContentType, "application/pdf")
                        append(
                            HttpHeaders.ContentDisposition,
                            ContentDisposition("vedlegg", listOf(HeaderValueParam("name", "vedlegg"))),
                        )
                    },
                ),
            ),
        )

        runBlocking {
            val (søknad, vedlegg) = taInnSøknadSomMultipart(mockMultiPartData, fixedClock).getOrNull().shouldNotBeNull()
            søknad.tiltak.aktivitetId shouldBe "123"
            vedlegg.map { it.contentType } shouldBe listOf(Detect.APPLICATON_PDF, Detect.APPLICATON_PDF)
        }
    }

    @Test
    fun `taInnSøknadSomMultipart gir ValideringFeilet ved ugyldig søknad`() {
        val introduksjonsprogram = Introduksjonsprogram(
            deltar = true,
            periode = Periode(
                fra = LocalDate.of(2025, 1, 2),
                til = LocalDate.of(2025, 1, 1),
            ),
        )

        val mockMultiPartData = MockMultiPartData(
            mutableListOf(
                PartData.FormItem(
                    spørsmålsbesvarelser(introduksjonsprogram = introduksjonsprogram).toJsonString(),
                    {},
                    Headers.build {
                        append(HttpHeaders.ContentType, "application/json")
                        append(
                            HttpHeaders.ContentDisposition,
                            ContentDisposition("søknad", listOf(HeaderValueParam("name", "søknad"))),
                        )
                    },
                ),
            ),
        )

        runBlocking {
            taInnSøknadSomMultipart(mockMultiPartData, fixedClock).leftOrNull().shouldBeInstanceOf<UgyldigSøknad.ValideringFeilet>()
        }
    }

    @Test
    fun `toSpørsmålsbesvarelser gir UkjentSkjemafelt ved ukjent form-nøkkel`() {
        val formItemMedUkjentNøkkel = PartData.FormItem(
            gyldigSpørsmålsbesvarelser.toJsonString(),
            {},
            Headers.build {
                append(HttpHeaders.ContentType, "application/json")
                append(
                    HttpHeaders.ContentDisposition,
                    ContentDisposition("ukjent", listOf(HeaderValueParam("name", "ukjent"))),
                )
            },
        )

        formItemMedUkjentNøkkel.toSpørsmålsbesvarelser(fixedClock).leftOrNull() shouldBe UgyldigSøknad.UkjentSkjemafelt
    }

    @Test
    fun `KunneIkkeLeseSøknad maskerer årsak i toString`() {
        val fnr = nyttTestFødselsnummer()
        val formItem = PartData.FormItem(
            """{"harBekreftetAlleOpplysninger": "$fnr"}""",
            {},
            Headers.build {
                append(HttpHeaders.ContentType, "application/json")
                append(
                    HttpHeaders.ContentDisposition,
                    ContentDisposition("søknad", listOf(HeaderValueParam("name", "søknad"))),
                )
            },
        )

        val feil = formItem.toSpørsmålsbesvarelser(fixedClock).leftOrNull()
            .shouldBeInstanceOf<UgyldigSøknad.KunneIkkeLeseSøknad>()

        feil.toString() shouldBe "KunneIkkeLeseSøknad(årsak=*****)"
        feil.toString() shouldNotContain fnr
        feil.begrunnelse().shouldNotBeBlank()
    }
}
