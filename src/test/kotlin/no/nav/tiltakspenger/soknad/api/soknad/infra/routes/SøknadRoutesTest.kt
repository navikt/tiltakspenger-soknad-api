package no.nav.tiltakspenger.soknad.api.soknad.infra.routes

import arrow.core.Either
import arrow.core.Nel
import io.github.oshai.kotlinlogging.Level
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.OutgoingContent
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import no.nav.tiltakspenger.libs.httpklient.HttpKlientError
import no.nav.tiltakspenger.libs.json.deserialize
import no.nav.tiltakspenger.libs.json.objectMapper
import no.nav.tiltakspenger.libs.ktor.common.ErrorJson
import no.nav.tiltakspenger.soknad.api.SØKNAD_PATH
import no.nav.tiltakspenger.soknad.api.antivirus.infra.AvKlient
import no.nav.tiltakspenger.soknad.api.antivirus.infra.AvService
import no.nav.tiltakspenger.soknad.api.antivirus.infra.AvSjekkResultat
import no.nav.tiltakspenger.soknad.api.soknad.ManueltRegistrertBarn
import no.nav.tiltakspenger.soknad.api.soknad.Oppholdssted
import no.nav.tiltakspenger.soknad.api.soknad.Periode
import no.nav.tiltakspenger.soknad.api.soknad.RegistrertBarn
import no.nav.tiltakspenger.soknad.api.soknad.Tiltak
import no.nav.tiltakspenger.soknad.api.soknad.validering.barnetillegg
import no.nav.tiltakspenger.soknad.api.soknad.validering.spørsmålsbesvarelser
import no.nav.tiltakspenger.soknad.api.soknad.validering.toJsonString
import no.nav.tiltakspenger.soknad.api.testutils.TestApplicationContext
import no.nav.tiltakspenger.soknad.api.testutils.enkelPdf
import no.nav.tiltakspenger.soknad.api.testutils.medTestApplikasjon
import no.nav.tiltakspenger.soknad.api.testutils.nyttTestFødselsnummer
import no.nav.tiltakspenger.soknad.api.testutils.postSøknad
import no.nav.tiltakspenger.soknad.api.testutils.syntetiskPng
import no.nav.tiltakspenger.soknad.api.vedlegg.MAKS_ANTALL_VEDLEGG
import no.nav.tiltakspenger.soknad.api.vedlegg.MAKS_BILDE_BREDDE_ELLER_HØYDE_PIKSLER
import no.nav.tiltakspenger.soknad.api.vedlegg.MAKS_BILDE_PIKSLER
import no.nav.tiltakspenger.soknad.api.vedlegg.MAKS_FILSTØRRELSE_BYTES
import no.nav.tiltakspenger.soknad.api.vedlegg.MAKS_FORESPØRSEL_BYTES
import no.nav.tiltakspenger.soknad.api.vedlegg.MAKS_TOTAL_FILSTØRRELSE_BYTES
import no.nav.tiltakspenger.soknad.api.vedlegg.Vedlegg
import no.nav.tiltakspenger.soknad.api.vedlegg.VedleggValideringsfeil
import org.junit.jupiter.api.Test
import tools.jackson.core.JacksonException
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate
import java.time.LocalDateTime

private const val GRENSE = "WebAppBoundary"

class SøknadRoutesTest {
    private val testFødselsnummer = nyttTestFødselsnummer()

    @Test
    fun `post uten token gir 401`() {
        medTestApplikasjon {
            postSøknad(token = null).status shouldBe HttpStatusCode.Unauthorized
        }
    }

    @Test
    fun `post med ukjent token gir 401`() {
        medTestApplikasjon {
            postSøknad(token = "ugyldigtoken").status shouldBe HttpStatusCode.Unauthorized
        }
    }

    @Test
    fun `post med token som har for lavt acr-nivå gir 401`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer, acr = "Level3")

            postSøknad(token).status shouldBe HttpStatusCode.Unauthorized
        }
    }

    @Test
    fun `post med gyldig søknad uten vedlegg gir 201 og lagrer søknaden`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            postSøknad(token).status shouldBe HttpStatusCode.Created

            val lagret = tac.søknadRepo.alle.single { it.fnr == testFødselsnummer }
            lagret.fnr shouldBe testFødselsnummer
            lagret.acr shouldBe "idporten-loa-high"
            lagret.vedlegg shouldBe emptyList()
        }
    }

    @Test
    fun `post med vedlegg virussjekker vedlegget og lagrer det`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            tac.clamAvTransport.leggIKøJson("""[{"filename":"0","result":"OK"}]""")

            postSøknad(token, vedlegg = listOf(enkelPdf())).status shouldBe HttpStatusCode.Created

            tac.clamAvTransport.mottatteKall.single().bodyTekst.contains("vedlegg-1.pdf") shouldBe false
            val lagret = tac.søknadRepo.alle.single()
            lagret.vedlegg.single().filnavn shouldBe "vedlegg-1.pdf"
            lagret.vedlegg.single().contentType shouldBe "application/pdf"
        }
    }

    @Test
    fun `post med vedlegg som har skråstrek i filnavnet gir 201`() {
        // ClamAV kjører filepath.Base på filnavnet, så "mappe/under.pdf" ville kommet tilbake som "under.pdf" og ikke matchet det vi sendte.
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            tac.clamAvTransport.leggIKøJson("""[{"filename":"0","result":"OK"}]""")

            postSøknad(token, vedlegg = listOf(enkelPdf()), vedleggsnavn = listOf("mappe/under.pdf")).status shouldBe HttpStatusCode.Created

            tac.clamAvTransport.mottatteKall.single().bodyTekst.contains("""filename="0"""") shouldBe true
            tac.søknadRepo.alle.single().vedlegg.single().filnavn shouldBe "mappe/under.pdf"
        }
    }

    @Test
    fun `post med maks antall vedlegg går gjennom`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            val filnavn = (1..MAKS_ANTALL_VEDLEGG).map { "vedlegg-$it.pdf" }
            tac.clamAvTransport.leggIKøJson(filnavn.indices.joinToString(",", "[", "]") { index -> """{"filename":"$index","result":"OK"}""" })

            postSøknad(token, vedlegg = List(MAKS_ANTALL_VEDLEGG) { enkelPdf() }).status shouldBe HttpStatusCode.Created

            tac.søknadRepo.alle.single().vedlegg.map { it.filnavn } shouldBe filnavn
        }
    }

    @Test
    fun `post med flere vedlegg enn maksgrensen gir 400 og virussjekker ingenting`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            postSøknad(token, vedlegg = List(MAKS_ANTALL_VEDLEGG + 1) { enkelPdf() }).status shouldBe HttpStatusCode.BadRequest

            tac.clamAvTransport.mottatteKall shouldBe emptyList()
            tac.søknadRepo.alle shouldBe emptyList()
            tac.metricsCollector.antallUgyldigeSøknaderCounter.count() shouldBe 1.0
        }
    }

    @Test
    fun `post med vedlegg over maks filstørrelse gir 400 og virussjekker ingenting`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            // Tika kjenner igjen PDF på de første bytene, så vi padder en ekte pdf i stedet for å bygge en på over 10 MB.
            val forStortVedlegg = enkelPdf() + ByteArray(MAKS_FILSTØRRELSE_BYTES)

            val response = postSøknad(token, vedlegg = listOf(forStortVedlegg), vedleggsnavn = listOf("sykmelding-ola-nordmann.pdf"))

            response.status shouldBe HttpStatusCode.BadRequest
            deserialize<ErrorJson>(response.bodyAsText()) shouldBe ErrorJson(
                melding = "1 av vedleggene er større enn maksgrensen på $MAKS_FILSTØRRELSE_BYTES bytes.",
                kode = "ugyldige_vedlegg",
            )
            response.bodyAsText() shouldNotContain "ola-nordmann"
            tac.søknadRoutesLogger.logglinjer.forEach { it.melding.orEmpty() shouldNotContain "ola-nordmann" }
            tac.clamAvTransport.mottatteKall shouldBe emptyList()
            tac.søknadRepo.alle shouldBe emptyList()
            tac.metricsCollector.antallUgyldigeSøknaderCounter.count() shouldBe 1.0
        }
    }

    @Test
    fun `post med korrupt pdf gir 400 og virussjekker ingenting`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            val response = postSøknad(token, vedlegg = listOf("%PDF-1.4\nikke en ekte pdf".toByteArray()))

            response.status shouldBe HttpStatusCode.BadRequest
            deserialize<ErrorJson>(response.bodyAsText()) shouldBe ErrorJson(
                melding = "Et av vedleggene er ikke en lesbar PDF-fil.",
                kode = "ugyldige_vedlegg",
            )
            tac.clamAvTransport.mottatteKall shouldBe emptyList()
            tac.søknadRepo.alle shouldBe emptyList()
            tac.metricsCollector.antallUgyldigeSøknaderCounter.count() shouldBe 1.0
        }
    }

    @Test
    fun `post med bilde over pikselgrensen gir 400 og virussjekker ingenting`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            val response = postSøknad(
                token,
                vedlegg = listOf(syntetiskPng(bredde = 10_000, høyde = 6_000)),
                vedleggsnavn = listOf("bilde.png"),
            )

            response.status shouldBe HttpStatusCode.BadRequest
            deserialize<ErrorJson>(response.bodyAsText()) shouldBe ErrorJson(
                melding = "Et av bildevedleggene overskrider maks tillatte dimensjoner ($MAKS_BILDE_BREDDE_ELLER_HØYDE_PIKSLER piksler eller $MAKS_BILDE_PIKSLER piksler totalt).",
                kode = "ugyldige_vedlegg",
            )
            tac.clamAvTransport.mottatteKall shouldBe emptyList()
            tac.søknadRepo.alle shouldBe emptyList()
            tac.metricsCollector.antallUgyldigeSøknaderCounter.count() shouldBe 1.0
        }
    }

    @Test
    fun `post med uleselig bilde gir 400 og virussjekker ingenting`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            val response = postSøknad(
                token,
                vedlegg = listOf(syntetiskPng(bredde = 0, høyde = 100)),
                vedleggsnavn = listOf("ødelagt.png"),
            )

            response.status shouldBe HttpStatusCode.BadRequest
            deserialize<ErrorJson>(response.bodyAsText()) shouldBe ErrorJson(
                melding = "Et av vedleggene er ikke et lesbart bilde.",
                kode = "ugyldige_vedlegg",
            )
            tac.clamAvTransport.mottatteKall shouldBe emptyList()
            tac.søknadRepo.alle shouldBe emptyList()
            tac.metricsCollector.antallUgyldigeSøknaderCounter.count() shouldBe 1.0
        }
    }

    @Test
    fun `begrunnelse for for stor samlet vedleggsstørrelse oppgir samlet størrelse og maksgrense`() {
        val feil = VedleggValideringsfeil.ForStorSamletStørrelse(samletStørrelse = MAKS_TOTAL_FILSTØRRELSE_BYTES + 1L)

        feil.begrunnelse() shouldBe
            "Vedleggene er til sammen ${MAKS_TOTAL_FILSTØRRELSE_BYTES + 1L} bytes, men kan til sammen være maks $MAKS_TOTAL_FILSTØRRELSE_BYTES bytes."
    }

    @Test
    fun `post med vedlegg som inneholder skadevare gir 400 og lagrer ingenting`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            tac.clamAvTransport.leggIKøJson("""[{"filename":"0","result":"FOUND"}]""")

            val response = postSøknad(token, vedlegg = listOf(enkelPdf()))

            response.status shouldBe HttpStatusCode.BadRequest
            deserialize<ErrorJson>(response.bodyAsText()) shouldBe ErrorJson(
                melding = "Vedlegget inneholder skadevare.",
                kode = "skadevare_funnet",
            )

            tac.søknadRepo.alle shouldBe emptyList()
        }
    }

    @Test
    fun `post gir 500 når virusskanningen av en fil feiler`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            tac.clamAvTransport.leggIKøJson("""[{"filename":"0","result":"ERROR"}]""")

            postSøknad(token, vedlegg = listOf(enkelPdf())).status shouldBe HttpStatusCode.InternalServerError

            tac.søknadRepo.alle shouldBe emptyList()
        }
    }

    @Test
    fun `post gir 500 når skanneresultatet mangler en fil vi sendte`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            tac.clamAvTransport.leggIKøJson("[]")

            postSøknad(token, vedlegg = listOf(enkelPdf())).status shouldBe HttpStatusCode.InternalServerError

            tac.søknadRepo.alle shouldBe emptyList()
        }
    }

    @Test
    fun `post gir 500 når kallet til ClamAV feiler`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            tac.clamAvTransport.leggIKøStatus(503, """[{"filename":"0","result":"ERROR","virus":"","error":"timeout"}]""")

            postSøknad(token, vedlegg = listOf(enkelPdf())).status shouldBe HttpStatusCode.InternalServerError

            tac.søknadRepo.alle shouldBe emptyList()
        }
    }

    @Test
    fun `post gir 500 når lagring av søknaden feiler`() {
        val tac = TestApplicationContext()
        tac.søknadRepo.kastVedLagring = RuntimeException("databasen er nede")

        medTestApplikasjon(tac) {
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            postSøknad(token).status shouldBe HttpStatusCode.InternalServerError
        }
    }

    @Test
    fun `post av søknad med samme tiltak, periode og svar som en mottatt søknad gir 409 og lagrer ingenting`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            val søknad = spørsmålsbesvarelser()
            postSøknad(token, søknadJson = søknad.toJsonString()).status shouldBe HttpStatusCode.Created
            val førsteSøknad = tac.søknadRepo.alle.single()

            val response = postSøknad(token, søknadJson = søknad.toJsonString())

            response.status shouldBe HttpStatusCode.Conflict
            val body = objectMapper.readTree(response.bodyAsText())
            body["kode"].asString() shouldBe "søknad_uten_endringer"
            LocalDateTime.parse(body["mottatt"].asString()) shouldBe førsteSøknad.opprettet
            tac.søknadRepo.alle shouldBe listOf(førsteSøknad)
            tac.metricsCollector.antallSøknaderUtenEndringerCounter.count() shouldBe 1.0
            tac.metricsCollector.antallFeiledeInnsendingerCounter.count() shouldBe 0.0
        }
    }

    @Test
    fun `post av søknad for samme tiltak og periode med endrede svar gir 201`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            val søknad = spørsmålsbesvarelser()
            postSøknad(token, søknadJson = søknad.toJsonString())

            val endret = søknad.copy(mottarAndreUtbetalinger = !søknad.mottarAndreUtbetalinger)
            postSøknad(token, søknadJson = endret.toJsonString()).status shouldBe HttpStatusCode.Created

            tac.søknadRepo.alle.size shouldBe 2
        }
    }

    @Test
    fun `post uten søknad-part gir 400`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            val response = postSøknad(token, søknadJson = null)

            response.status shouldBe HttpStatusCode.BadRequest
            deserialize<ErrorJson>(response.bodyAsText()) shouldBe ErrorJson(
                melding = "Forespørselen mangler søknaden.",
                kode = "mangler_søknad",
            )
            tac.metricsCollector.antallUgyldigeSøknaderCounter.count() shouldBe 1.0
            tac.metricsCollector.antallFeiledeInnsendingerCounter.count() shouldBe 0.0
        }
    }

    @Test
    fun `post med ukjent form-item gir 400`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            val response = postSøknad(token, søknadJson = null, ukjentFormItem = true)

            response.status shouldBe HttpStatusCode.BadRequest
            deserialize<ErrorJson>(response.bodyAsText()) shouldBe ErrorJson(
                melding = "Forespørselen inneholder et ukjent skjemafelt.",
                kode = "ukjent_skjemafelt",
            )
            tac.metricsCollector.antallFeiledeInnsendingerCounter.count() shouldBe 0.0
        }
    }

    @Test
    fun `post med søknad som ikke validerer gir 400`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            // Fra-dato etter til-dato: brytes av valideringen i taInnSøknadSomMultipart.
            val ugyldigTiltak = Tiltak(
                aktivitetId = "123",
                periode = Periode(fra = LocalDate.of(2025, 1, 2), til = LocalDate.of(2025, 1, 1)),
                arenaRegistrertPeriode = null,
                arrangør = "test",
                type = "test",
                typeNavn = "test",
                gjennomforingId = null,
                visningsnavn = null,
            )
            val ugyldig = spørsmålsbesvarelser(tiltak = ugyldigTiltak)

            val response = postSøknad(token, søknadJson = ugyldig.toJsonString())

            response.status shouldBe HttpStatusCode.BadRequest
            val feil = deserialize<ErrorJson>(response.bodyAsText())
            feil.kode shouldBe "ugyldig_søknad"
            feil.melding.lines().first() shouldBe "Perioden på tiltaket er ugyldig. Fra-dato må være tidligere enn, eller lik, til-dato."
            tac.metricsCollector.antallFeiledeInnsendingerCounter.count() shouldBe 0.0
        }
    }

    @Test
    fun `post med ja på barnetillegg og barn med oppholdssted gir 201 og lagrer svarene`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            val søknad = spørsmålsbesvarelser(
                barnetillegg = barnetillegg(
                    søkerOmBarnetillegg = true,
                    manueltRegistrerteBarnSøktBarnetilleggFor = listOf(manueltBarn(Oppholdssted.IKKE_EØS_LAND)),
                    registrerteBarnSøktBarnetilleggFor = listOf(registrertBarn(Oppholdssted.ANNET_EØS_LAND)),
                ),
            )

            postSøknad(token, søknadJson = søknad.toJsonString()).status shouldBe HttpStatusCode.Created

            val barnetillegg = tac.søknadRepo.alle.single().søknadSpm.barnetillegg
            barnetillegg.søkerOmBarnetillegg shouldBe true
            barnetillegg.registrerteBarnSøktBarnetilleggFor.single().oppholdssted shouldBe Oppholdssted.ANNET_EØS_LAND
            barnetillegg.manueltRegistrerteBarnSøktBarnetilleggFor.single().oppholdssted shouldBe Oppholdssted.IKKE_EØS_LAND
        }
    }

    @Test
    fun `post med nei på barnetillegg og ingen barn gir 201`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            val søknad = spørsmålsbesvarelser(
                barnetillegg = barnetillegg(
                    søkerOmBarnetillegg = false,
                    manueltRegistrerteBarnSøktBarnetilleggFor = emptyList(),
                    registrerteBarnSøktBarnetilleggFor = emptyList(),
                ),
            )

            postSøknad(token, søknadJson = søknad.toJsonString()).status shouldBe HttpStatusCode.Created

            tac.søknadRepo.alle.single().søknadSpm.barnetillegg.søkerOmBarnetillegg shouldBe false
        }
    }

    @Test
    fun `post med ja på barnetillegg uten barn gir 400 og lagrer ingenting`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            val søknad = spørsmålsbesvarelser(
                barnetillegg = barnetillegg(
                    søkerOmBarnetillegg = true,
                    manueltRegistrerteBarnSøktBarnetilleggFor = emptyList(),
                    registrerteBarnSøktBarnetilleggFor = emptyList(),
                ),
            )

            postSøknad(token, søknadJson = søknad.toJsonString()).status shouldBe HttpStatusCode.BadRequest
            tac.søknadRepo.alle shouldBe emptyList()
        }
    }

    @Test
    fun `post med nei på barnetillegg og barn gir 400 og lagrer ingenting`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            val søknad = spørsmålsbesvarelser(
                barnetillegg = barnetillegg(
                    søkerOmBarnetillegg = false,
                    manueltRegistrerteBarnSøktBarnetilleggFor = emptyList(),
                    registrerteBarnSøktBarnetilleggFor = listOf(registrertBarn(Oppholdssted.NORGE)),
                ),
            )

            postSøknad(token, søknadJson = søknad.toJsonString()).status shouldBe HttpStatusCode.BadRequest
            tac.søknadRepo.alle shouldBe emptyList()
        }
    }

    @Test
    fun `post med barn uten noe svar om oppholdssted gir 400 og lagrer ingenting`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            val søknad = spørsmålsbesvarelser(
                barnetillegg = barnetillegg(
                    søkerOmBarnetillegg = true,
                    manueltRegistrerteBarnSøktBarnetilleggFor = emptyList(),
                    registrerteBarnSøktBarnetilleggFor = listOf(registrertBarn(Oppholdssted.NORGE)),
                ),
            )
            val json = objectMapper.readTree(søknad.toJsonString()) as ObjectNode
            val barn = json["barnetillegg"]["registrerteBarnSøktBarnetilleggFor"][0] as ObjectNode
            barn.remove(listOf("oppholdssted", "oppholdInnenforEøs"))

            postSøknad(token, søknadJson = json.toString()).status shouldBe HttpStatusCode.BadRequest
            tac.søknadRepo.alle shouldBe emptyList()
        }
    }

    @Test
    fun `post med barn der oppholdssted og oppholdInnenforEøs motsier hverandre gir 400`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            val søknad = spørsmålsbesvarelser(
                barnetillegg = barnetillegg(
                    søkerOmBarnetillegg = true,
                    manueltRegistrerteBarnSøktBarnetilleggFor = emptyList(),
                    registrerteBarnSøktBarnetilleggFor = listOf(registrertBarn(Oppholdssted.IKKE_EØS_LAND)),
                ),
            )
            val json = objectMapper.readTree(søknad.toJsonString()) as ObjectNode
            (json["barnetillegg"]["registrerteBarnSøktBarnetilleggFor"][0] as ObjectNode).put("oppholdInnenforEøs", true)

            postSøknad(token, søknadJson = json.toString()).status shouldBe HttpStatusCode.BadRequest
            tac.søknadRepo.alle shouldBe emptyList()
        }
    }

    @Test
    fun `post med søknad som ikke er gyldig json gir 400`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            val response = postSøknad(token, søknadJson = "{ikke json")

            response.status shouldBe HttpStatusCode.BadRequest
            deserialize<ErrorJson>(response.bodyAsText()) shouldBe ErrorJson(
                melding = "Kunne ikke lese søknaden.",
                kode = "kunne_ikke_lese_søknad",
            )
            tac.søknadRepo.alle shouldBe emptyList()
            tac.metricsCollector.antallFeiledeInnsendingerCounter.count() shouldBe 0.0
        }
    }

    private fun registrertBarn(oppholdssted: Oppholdssted) = RegistrertBarn(
        fnr = nyttTestFødselsnummer(),
        fornavn = "Fornavn",
        mellomnavn = null,
        etternavn = "Etternavn",
        fødselsdato = LocalDate.of(2020, 1, 1),
        oppholdInnenforEøs = null,
        oppholdssted = oppholdssted,
    )

    private fun manueltBarn(oppholdssted: Oppholdssted) = ManueltRegistrertBarn(
        fornavn = "Manuelt",
        mellomnavn = null,
        etternavn = "Barn",
        fødselsdato = LocalDate.of(2021, 1, 1),
        oppholdInnenforEøs = null,
        oppholdssted = oppholdssted,
    )

    @Test
    fun `post med vedlegg av ikke-støttet filtype gir 400 og virussjekker ingenting`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            val response = postSøknad(token, vedlegg = listOf("ikke en pdf".toByteArray()))

            response.status shouldBe HttpStatusCode.BadRequest
            deserialize<ErrorJson>(response.bodyAsText()) shouldBe ErrorJson(
                melding = "Vedleggstypen støttes ikke.",
                kode = "vedleggstype_ikke_støttet",
            )
            tac.clamAvTransport.mottatteKall shouldBe emptyList()
            tac.søknadRepo.alle shouldBe emptyList()
            tac.metricsCollector.antallUgyldigeSøknaderCounter.count() shouldBe 1.0
            tac.metricsCollector.antallFeiledeInnsendingerCounter.count() shouldBe 0.0
        }
    }

    @Test
    fun `ugyldig søknad med registrert barn gir 400 og logger verken fnr, navn eller svarene`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            val barnetsFnr = nyttTestFødselsnummer()
            val barn = RegistrertBarn(
                fnr = barnetsFnr,
                fornavn = "Barnefornavn",
                mellomnavn = null,
                etternavn = "Barneetternavn",
                fødselsdato = LocalDate.of(2020, 1, 1),
                oppholdInnenforEøs = null,
                oppholdssted = Oppholdssted.NORGE,
            )
            // Barn uten at det søkes om barnetillegg brytes av valideringen.
            val søknad = spørsmålsbesvarelser(
                barnetillegg = barnetillegg(
                    søkerOmBarnetillegg = false,
                    manueltRegistrerteBarnSøktBarnetilleggFor = emptyList(),
                    registrerteBarnSøktBarnetilleggFor = listOf(barn),
                ),
            )

            postSøknad(token, søknadJson = søknad.toJsonString()).status shouldBe HttpStatusCode.BadRequest

            tac.metricsCollector.antallUgyldigeSøknaderCounter.count() shouldBe 1.0
            tac.metricsCollector.antallFeiledeInnsendingerCounter.count() shouldBe 0.0
            val logger = tac.søknadRoutesLogger
            logger.linjerPå(Level.ERROR) shouldBe emptyList()
            logger.linjerPå(Level.WARN).size shouldBe 1
            logger.logglinjer.forEach { linje ->
                linje.feil shouldBe null
                val melding = linje.melding.orEmpty()
                listOf(barnetsFnr, testFødselsnummer, "Barnefornavn", "Barneetternavn", "SpørsmålsbesvarelserDTO", "registrerteBarnSøktBarnetilleggFor", "fødselsdato").forEach {
                    melding shouldNotContain it
                }
            }
        }
    }

    @Test
    fun `søknad med fnr i et boolsk felt gir 400 uten at fnr havner i loggen`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            val fnrIFeilFelt = nyttTestFødselsnummer()
            val json = objectMapper.readTree(spørsmålsbesvarelser().toJsonString()) as ObjectNode
            json.put("harBekreftetAlleOpplysninger", fnrIFeilFelt)

            val response = postSøknad(token, søknadJson = json.toString())

            response.status shouldBe HttpStatusCode.BadRequest
            deserialize<ErrorJson>(response.bodyAsText()) shouldBe ErrorJson(
                melding = "Kunne ikke lese søknaden.",
                kode = "kunne_ikke_lese_søknad",
            )
            tac.metricsCollector.antallFeiledeInnsendingerCounter.count() shouldBe 0.0
            tac.søknadRoutesLogger.linjerPå(Level.WARN).single().melding.orEmpty() shouldContain tac.sikkerlogg.seSikkerlogg
            tac.søknadRoutesLogger.logglinjer.forEach { linje ->
                linje.feil shouldBe null
                linje.melding.orEmpty() shouldNotContain fnrIFeilFelt
            }
            tac.sikkerlogg.linjerPå(Level.WARN).single().feil.shouldBeInstanceOf<JacksonException>()
        }
    }

    @Test
    fun `uventet feil gir 500, teller som driftsfeil og logges på error`() {
        val tac = object : TestApplicationContext() {
            override val avService = AvService(
                avKlient = object : AvKlient {
                    override suspend fun scan(vedleggsListe: Nel<Vedlegg>): Either<HttpKlientError, List<AvSjekkResultat>> = throw IllegalStateException("uventet")
                },
                sikkerlogg = sikkerlogg,
            )
        }
        medTestApplikasjon(tac) {
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            postSøknad(token, vedlegg = listOf(enkelPdf())).status shouldBe HttpStatusCode.InternalServerError

            tac.søknadRepo.alle shouldBe emptyList()
            tac.metricsCollector.antallFeiledeInnsendingerCounter.count() shouldBe 1.0
            tac.metricsCollector.antallUgyldigeSøknaderCounter.count() shouldBe 0.0
            tac.søknadRoutesLogger.linjerPå(Level.ERROR).single().feil.shouldBeInstanceOf<IllegalStateException>()
        }
    }

    @Test
    fun `post som ikke er multipart gir 400 og teller som brukerfeil`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            val response = client.post(SØKNAD_PATH) {
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(spørsmålsbesvarelser().toJsonString())
            }

            response.status shouldBe HttpStatusCode.BadRequest
            deserialize<ErrorJson>(response.bodyAsText()) shouldBe ErrorJson(
                melding = "Søknaden må sendes som multipart/form-data.",
                kode = "ikke_multipart",
            )
            tac.metricsCollector.antallUgyldigeSøknaderCounter.count() shouldBe 1.0
            tac.metricsCollector.antallFeiledeInnsendingerCounter.count() shouldBe 0.0
        }
    }

    @Test
    fun `post med Content-Length over grensen gir 413 før ruta leser body`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            val response = client.post(SØKNAD_PATH) {
                header(HttpHeaders.Authorization, "Bearer $token")
                setBody(ByteArrayContent(ByteArray((MAKS_FORESPØRSEL_BYTES + 1).toInt()), ContentType.MultiPart.FormData.withParameter("boundary", GRENSE)))
            }

            response.status shouldBe HttpStatusCode.PayloadTooLarge
            deserialize<ErrorJson>(response.bodyAsText()) shouldBe ErrorJson(
                melding = "Forespørselen er for stor.",
                kode = "for_stor_forespørsel",
            )
            tac.clamAvTransport.mottatteKall shouldBe emptyList()
            tac.søknadRepo.alle shouldBe emptyList()
            tac.metricsCollector.antallUgyldigeSøknaderCounter.count() shouldBe 0.0
            tac.metricsCollector.antallFeiledeInnsendingerCounter.count() shouldBe 0.0
        }
    }

    @Test
    fun `chunked post over grensen gir 413 med begrunnelse og teller som brukerfeil`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)

            postChunketSøknad(token, vedlegg = enkelPdf() + ByteArray(MAKS_FORESPØRSEL_BYTES.toInt())) shouldBe HttpStatusCode.PayloadTooLarge

            // Serveren svarer før klienten er ferdig med å skrive, så testklienten får ikke lest svarteksten, og begrunnelsen kontrolleres i loggen.
            tac.søknadRoutesLogger.linjerPå(Level.WARN).single().melding shouldBe "Avviste ugyldig søknad: Forespørselen er for stor."
            tac.clamAvTransport.mottatteKall shouldBe emptyList()
            tac.søknadRepo.alle shouldBe emptyList()
            tac.metricsCollector.antallUgyldigeSøknaderCounter.count() shouldBe 1.0
            tac.metricsCollector.antallFeiledeInnsendingerCounter.count() shouldBe 0.0
            tac.søknadRoutesLogger.linjerPå(Level.ERROR) shouldBe emptyList()
        }
    }

    @Test
    fun `chunked post under grensen gir 201`() {
        medTestApplikasjon { tac ->
            val token = tac.texasClient.leggTilBrukertoken(testFødselsnummer)
            tac.clamAvTransport.leggIKøJson("""[{"filename":"0","result":"OK"}]""")

            postChunketSøknad(token, vedlegg = enkelPdf()) shouldBe HttpStatusCode.Created

            tac.søknadRepo.alle.single().vedlegg.single().filnavn shouldBe "vedlegg.pdf"
        }
    }

    /** Sender søknaden og ett vedlegg som multipart uten Content-Length, slik at bare grensen i selve lesingen kan stoppe den. */
    private suspend fun ApplicationTestBuilder.postChunketSøknad(token: String, vedlegg: ByteArray): HttpStatusCode {
        val start = (
            "--$GRENSE\r\n" +
                "Content-Disposition: form-data; name=\"søknad\"\r\n" +
                "Content-Type: application/json\r\n\r\n" +
                spørsmålsbesvarelser().toJsonString() + "\r\n" +
                "--$GRENSE\r\n" +
                "Content-Disposition: form-data; name=\"vedlegg\"; filename=\"vedlegg.pdf\"\r\n" +
                "Content-Type: application/pdf\r\n\r\n"
            ).toByteArray()
        val slutt = "\r\n--$GRENSE--\r\n".toByteArray()
        return client.preparePost(SØKNAD_PATH) {
            header(HttpHeaders.Authorization, "Bearer $token")
            setBody(
                object : OutgoingContent.WriteChannelContent() {
                    override val contentType = ContentType.MultiPart.FormData.withParameter("boundary", GRENSE)

                    override suspend fun writeTo(channel: ByteWriteChannel) {
                        channel.writeFully(start)
                        for (fra in vedlegg.indices step 1_000_000) {
                            channel.writeFully(vedlegg, fra, minOf(fra + 1_000_000, vedlegg.size))
                        }
                        channel.writeFully(slutt)
                    }
                },
            )
        }.execute { it.status }
    }
}
