package no.nav.tiltakspenger.soknad.api.infra

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.jackson3.JacksonConverter
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.authentication
import io.ktor.server.metrics.micrometer.MicrometerMetrics
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.server.plugins.callid.CallId
import io.ktor.server.plugins.callid.callId
import io.ktor.server.plugins.callid.callIdMdc
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.routing.routing
import no.nav.tiltakspenger.libs.json.objectMapper
import no.nav.tiltakspenger.libs.ktor.common.oppstart.Readiness
import no.nav.tiltakspenger.libs.ktor.common.oppstart.healthRoutes
import no.nav.tiltakspenger.libs.ktor.common.respond500InternalServerError
import no.nav.tiltakspenger.libs.ktor.common.respondError
import no.nav.tiltakspenger.libs.texas.IdentityProvider
import no.nav.tiltakspenger.libs.texas.TexasAuthenticationProvider
import no.nav.tiltakspenger.soknad.api.CALL_ID_MDC_KEY
import no.nav.tiltakspenger.soknad.api.PERSONALIA_PATH
import no.nav.tiltakspenger.soknad.api.SAKSBEHANDLING_PATH
import no.nav.tiltakspenger.soknad.api.SØKNAD_PATH
import no.nav.tiltakspenger.soknad.api.TILTAK_PATH
import no.nav.tiltakspenger.soknad.api.infra.metrics.metricRoutes
import no.nav.tiltakspenger.soknad.api.person.infra.routes.pdlRoutes
import no.nav.tiltakspenger.soknad.api.søknad.infra.routes.behandlingsutfallRoutes
import no.nav.tiltakspenger.soknad.api.søknad.infra.routes.søknadRoutes
import no.nav.tiltakspenger.soknad.api.tiltak.infra.routes.tiltakRoutes
import java.util.UUID.randomUUID
import kotlin.coroutines.cancellation.CancellationException

fun Application.ktorSetup(
    context: ApplicationContext,
    readiness: Readiness,
) {
    installCallLogging()
    installJacksonFeature()
    installStatusPages()
    installMetrikker(context)

    setupRouting(context, readiness)
}

fun Application.setupRouting(
    context: ApplicationContext,
    readiness: Readiness,
) {
    authentication {
        register(
            TexasAuthenticationProvider(
                TexasAuthenticationProvider.Config(
                    name = IdentityProvider.TOKENX.value,
                    texasClient = context.texasClient,
                    identityProvider = IdentityProvider.TOKENX,
                    requireIdportenLevelHigh = true,
                ),
            ),
        )
        register(
            TexasAuthenticationProvider(
                TexasAuthenticationProvider.Config(
                    name = IdentityProvider.AZUREAD.value,
                    texasClient = context.texasClient,
                    identityProvider = IdentityProvider.AZUREAD,
                ),
            ),
        )
    }

    routing {
        authenticate(IdentityProvider.TOKENX.value) {
            pdlRoutes(
                pdlService = context.pdlService,
                tiltakService = context.tiltakService,
                metricsCollector = context.metricsCollector,
            )
            søknadRoutes(
                avService = context.avService,
                metricsCollector = context.metricsCollector,
                nySøknadService = context.nySøknadService,
                clock = context.clock,
                log = context.søknadRoutesLogger,
                sikkerlogg = context.sikkerlogg,
            )
            tiltakRoutes(
                tiltakService = context.tiltakService,
                metricsCollector = context.metricsCollector,
                pdlService = context.pdlService,
            )
        }
        authenticate(IdentityProvider.AZUREAD.value) {
            behandlingsutfallRoutes(behandlingsutfallService = context.behandlingsutfallService)
        }
        healthRoutes { readiness.erKlar() }
        metricRoutes(context.meterRegistry)
    }
}

/**
 * Kobler Ktor-metrikkene til registeret appen allerede eier.
 * Pluginen tar med seg standardbinderne for JVM og prosess, så `jvm_memory_used_bytes` og resten av dem kommer herfra.
 */
fun Application.installMetrikker(context: ApplicationContext) {
    install(MicrometerMetrics) {
        registry = context.meterRegistry
    }
}

fun Application.installJacksonFeature() {
    install(ContentNegotiation) {
        register(ContentType.Application.Json, JacksonConverter(objectMapper))
    }
}

fun Application.installStatusPages() {
    val log = KotlinLogging.logger { }
    install(StatusPages) {
        exception<CancellationException> { _, cause ->
            throw cause
        }
        exception<PayloadTooLargeException> { call, _ ->
            call.respondError(
                status = HttpStatusCode.PayloadTooLarge,
                melding = "Forespørselen er for stor.",
                kode = "for_stor_forespørsel",
            )
        }
        exception<Throwable> { call, cause ->
            log.error(cause) { "Uhåndtert feil i ${call.request.httpMethod.value} ${call.request.path()}" }
            call.respond500InternalServerError(melding = "Noe gikk galt på serversiden.", kode = "server_feil")
        }
    }
}

fun Application.installCallLogging() {
    install(CallId) {
        generate { randomUUID().toString() }
    }
    install(CallLogging) {
        callIdMdc(CALL_ID_MDC_KEY)
        filter { call ->
            val path = call.request.path()
            path.startsWith(SØKNAD_PATH) ||
                path.startsWith(PERSONALIA_PATH) ||
                path.startsWith(TILTAK_PATH) ||
                path.startsWith(SAKSBEHANDLING_PATH)
        }
        format { call ->
            val status = call.response.status()
            val httpMethod = call.request.httpMethod.value
            val path = call.request.path()
            val userAgent = call.request.headers["User-Agent"]
            val callId = call.callId
            "Status: $status, HTTP method: $httpMethod, Path: $path, Call-id: $callId, User agent: $userAgent"
        }
    }
}
