package no.nav.tiltakspenger.soknad.api

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.routing.get
import no.nav.tiltakspenger.libs.json.deserialize
import no.nav.tiltakspenger.libs.ktor.common.ErrorJson
import no.nav.tiltakspenger.soknad.api.testutils.medTestApplikasjon
import org.junit.jupiter.api.Test
import kotlin.coroutines.cancellation.CancellationException

class KtorSetupTest {
    @Test
    fun `ktorSetup setter opp helseruter, metrics, call-logging og autentiserte ruter`() {
        medTestApplikasjon { _ ->
            client.get("/isalive").status shouldBe HttpStatusCode.OK
            // En nyopprettet Readiness er ikke klar før livssyklusen har satt den klar.
            client.get("/isready").status shouldBe HttpStatusCode.ServiceUnavailable
            client.get("/metrics").status shouldBe HttpStatusCode.OK
            // Uten gyldig token svarer de autentiserte rutene 401.
            // Kallene mot søknad-, personalia- og tiltak-stiene treffer samtidig CallLogging-filteret og formatteren.
            client.post(SØKNAD_PATH).status shouldBe HttpStatusCode.Unauthorized
            client.get(PERSONALIA_PATH).status shouldBe HttpStatusCode.Unauthorized
            client.get(TILTAK_PATH).status shouldBe HttpStatusCode.Unauthorized
        }
    }

    @Test
    fun `uhåndterte feil i en rute gir 500 med ErrorJson via StatusPages`() {
        medTestApplikasjon { _ ->
            routing {
                get("/uventet-feil") {
                    error("uventet")
                }
            }

            val response = client.get("/uventet-feil")

            response.status shouldBe HttpStatusCode.InternalServerError
            deserialize<ErrorJson>(response.bodyAsText()) shouldBe ErrorJson(
                melding = "Noe gikk galt på serversiden.",
                kode = "server_feil",
            )
        }
    }

    @Test
    fun `CancellationException i en rute kastes videre uten ErrorJson-svar fra StatusPages`() {
        medTestApplikasjon { _ ->
            routing {
                get("/avbrutt") {
                    throw CancellationException("klienten brøt")
                }
            }

            val response = client.get("/avbrutt")

            response.bodyAsText() shouldNotContain "server_feil"
        }
    }
}
