package no.nav.tiltakspenger.soknad.api.søknad.infra.routes

import arrow.core.Either
import arrow.core.getOrElse
import arrow.core.raise.either
import arrow.core.toNonEmptyListOrNull
import io.github.oshai.kotlinlogging.KLogger
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.MultiPartData
import io.ktor.server.auth.principal
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import no.nav.tiltakspenger.libs.common.nå
import no.nav.tiltakspenger.libs.ktor.common.respond400BadRequest
import no.nav.tiltakspenger.libs.ktor.common.respond409Conflict
import no.nav.tiltakspenger.libs.ktor.common.respond500InternalServerError
import no.nav.tiltakspenger.libs.ktor.common.respondError
import no.nav.tiltakspenger.libs.logging.Sikkerlogg
import no.nav.tiltakspenger.libs.texas.TexasPrincipalExternalUser
import no.nav.tiltakspenger.soknad.api.SØKNAD_PATH
import no.nav.tiltakspenger.soknad.api.infra.metrics.MetricsCollector
import no.nav.tiltakspenger.soknad.api.søknad.KunneIkkeMottaNySøknad
import no.nav.tiltakspenger.soknad.api.søknad.NySøknadCommand
import no.nav.tiltakspenger.soknad.api.søknad.NySøknadService
import no.nav.tiltakspenger.soknad.api.vedlegg.MAKS_ANTALL_VEDLEGG
import no.nav.tiltakspenger.soknad.api.vedlegg.MAKS_BILDE_BREDDE_ELLER_HØYDE_PIKSLER
import no.nav.tiltakspenger.soknad.api.vedlegg.MAKS_BILDE_PIKSLER
import no.nav.tiltakspenger.soknad.api.vedlegg.MAKS_FILSTØRRELSE_BYTES
import no.nav.tiltakspenger.soknad.api.vedlegg.MAKS_FORESPØRSEL_BYTES
import no.nav.tiltakspenger.soknad.api.vedlegg.MAKS_TOTAL_FILSTØRRELSE_BYTES
import no.nav.tiltakspenger.soknad.api.vedlegg.VedleggValideringsfeil
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.AvService
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.VirussjekkFeil
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.validering.erLesbarPdf
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.validering.lesBildeDimensjoner
import no.nav.tiltakspenger.soknad.api.vedlegg.validerVedlegg
import java.time.Clock
import kotlin.coroutines.cancellation.CancellationException

fun Route.søknadRoutes(
    nySøknadService: NySøknadService,
    avService: AvService,
    metricsCollector: MetricsCollector,
    clock: Clock,
    log: KLogger,
    sikkerlogg: Sikkerlogg,
) {
    route(SØKNAD_PATH) {
        install(RequestBodyLimit) {
            bodyLimit { MAKS_FORESPØRSEL_BYTES }
        }
        post {
            log.info { "Mottatt kall til $SØKNAD_PATH" }
            val requestTimer = metricsCollector.startSøknadsmottak()
            try {
                val principal =
                    call.principal<TexasPrincipalExternalUser>() ?: throw IllegalStateException("Mangler principal")
                val innsendingTidspunkt = nå(clock)
                val søknadOgVedlegg = either {
                    val multipart = Either.catchOrThrow<ContentTransformationException, MultiPartData> {
                        call.receiveMultipart()
                    }.mapLeft { UgyldigSøknad.IkkeMultipart }.bind()
                    taInnSøknadSomMultipart(multipart, clock).bind()
                }
                val (brukersBesvarelser, vedlegg) = søknadOgVedlegg.getOrElse { ugyldigSøknad ->
                    // Brukerfeil, ikke driftsfeil: telles som ugyldig søknad og logges på warn med fast begrunnelse.
                    val begrunnelse = ugyldigSøknad.begrunnelse()
                    if (ugyldigSøknad is UgyldigSøknad.KunneIkkeLeseSøknad) {
                        log.warn { "Avviste ugyldig søknad: $begrunnelse ${sikkerlogg.seSikkerlogg}" }
                        sikkerlogg.warn(ugyldigSøknad.årsak) { "Kunne ikke lese innsendt søknad som JSON." }
                    } else {
                        log.warn { "Avviste ugyldig søknad: $begrunnelse" }
                    }
                    metricsCollector.antallUgyldigeSøknaderCounter.increment()
                    requestTimer.stop(metricsCollector.søknadsmottakLatency)
                    return@post call.respondError(
                        status = ugyldigSøknad.httpStatus(),
                        melding = begrunnelse,
                        kode = ugyldigSøknad.kode(),
                    )
                }
                // Sjekkes før virussjekken, slik at vi ikke sender vedlegg vi uansett avviser videre til ClamAV.
                // Dette er brukerfeil, ikke driftsfeil: vi teller kun ugyldige søknader og logger på warn, så «Mottak av søknad har feilet» ikke fyrer på en helt normal 400.
                val vedleggsfeil = vedlegg.validerVedlegg(::erLesbarPdf, ::lesBildeDimensjoner).leftOrNull()
                if (vedleggsfeil != null) {
                    val begrunnelser = vedleggsfeil.map { it.begrunnelse() }
                    log.warn { "Avviste søknad med ugyldige vedlegg: ${begrunnelser.joinToString(" ")}" }
                    metricsCollector.antallUgyldigeSøknaderCounter.increment()
                    requestTimer.stop(metricsCollector.søknadsmottakLatency)
                    return@post call.respond400BadRequest(
                        melding = begrunnelser.joinToString("\n"),
                        kode = "ugyldige_vedlegg",
                    )
                }
                vedlegg.toNonEmptyListOrNull()?.let { vedleggSomSkalSkannes ->
                    log.info { "Utfører virussjekk" }
                    // Feilen er allerede logget i AvService; ruta velger bare status.
                    // Skadevare er brukerens feil (400), resten er vår (500).
                    val virussjekkFeil = avService.gjørVirussjekkAvVedlegg(vedleggSomSkalSkannes).leftOrNull()
                    if (virussjekkFeil != null) {
                        metricsCollector.antallFeiledeInnsendingerCounter.increment()
                        requestTimer.stop(metricsCollector.søknadsmottakLatency)
                        if (virussjekkFeil is VirussjekkFeil.SkadevareFunnet) {
                            metricsCollector.antallUgyldigeSøknaderCounter.increment()
                            return@post call.respond400BadRequest(
                                melding = "Vedlegget inneholder skadevare.",
                                kode = "skadevare_funnet",
                            )
                        }
                        return@post call.respond500InternalServerError(
                            melding = "Noe gikk galt på serversiden.",
                            kode = "server_feil",
                        )
                    }
                }
                val fødselsnummer = principal.fnr
                val acr = principal.claims["acr"]!!.toString()

                val command = NySøknadCommand(
                    brukersBesvarelser = brukersBesvarelser,
                    acr = acr,
                    fnr = fødselsnummer.verdi,
                    vedlegg = vedlegg,
                    innsendingTidspunkt = innsendingTidspunkt,
                )
                nySøknadService.nySøknad(command).fold(
                    { feil ->
                        requestTimer.stop(metricsCollector.søknadsmottakLatency)
                        when (feil) {
                            is KunneIkkeMottaNySøknad.IngenEndringer -> {
                                // Brukerfeil, ikke driftsfeil: telles for seg, så «Mottak av søknad har feilet» ikke fyrer.
                                metricsCollector.antallSøknaderUtenEndringerCounter.increment()
                                call.respond409Conflict(
                                    SøknadUtenEndringerResponse(mottatt = feil.tidligereSøknad.mottatt),
                                )
                            }

                            KunneIkkeMottaNySøknad.KunneIkkeLagreSøknad -> {
                                metricsCollector.antallFeiledeInnsendingerCounter.increment()
                                call.respond500InternalServerError(
                                    melding = "Noe gikk galt på serversiden.",
                                    kode = "server_feil",
                                )
                            }
                        }
                    },
                    {
                        // Dette kan flyttes ut til funksjoner med try/catch og logging
                        // Kan legge til egen teller som teller antall søknader som er journalført og sendt til saksbehandling-apo
                        metricsCollector.antallSøknaderMottattCounter.increment()
                        requestTimer.stop(metricsCollector.søknadsmottakLatency)

                        val søknadResponse = SøknadResponse(
                            innsendingTidspunkt = innsendingTidspunkt,
                        )
                        call.respond(status = HttpStatusCode.Created, message = søknadResponse)
                    },
                )
            } catch (avbrutt: CancellationException) {
                // Klienten har brutt forbindelsen, for eksempel etter et 413-svar mens den fortsatt sendte, og det er ingen driftsfeil.
                throw avbrutt
            } catch (exception: Exception) {
                // Bare uventede feil havner her, og de teller som driftsfeil som utløser alarmen «Mottak av søknad har feilet».
                log.error(exception) { "Uventet feil ved mottak av søknad" }
                metricsCollector.antallFeiledeInnsendingerCounter.increment()
                requestTimer.stop(metricsCollector.søknadsmottakLatency)
                call.respond500InternalServerError(
                    melding = "Noe gikk galt på serversiden.",
                    kode = "server_feil",
                )
            }
        }
    }.also { log.info { "satt opp endepunkt /soknad" } }
}

private fun UgyldigSøknad.kode(): String = when (this) {
    UgyldigSøknad.IkkeMultipart -> "ikke_multipart"
    UgyldigSøknad.ManglerSøknad -> "mangler_søknad"
    UgyldigSøknad.UkjentSkjemafelt -> "ukjent_skjemafelt"
    is UgyldigSøknad.KunneIkkeLeseSøknad -> "kunne_ikke_lese_søknad"
    is UgyldigSøknad.ValideringFeilet -> "ugyldig_søknad"
    UgyldigSøknad.VedleggstypeIkkeStøttet -> "vedleggstype_ikke_støttet"
    UgyldigSøknad.ForStorForespørsel -> "for_stor_forespørsel"
}

private fun UgyldigSøknad.begrunnelse(): String = when (this) {
    UgyldigSøknad.IkkeMultipart -> "Søknaden må sendes som multipart/form-data."
    UgyldigSøknad.ManglerSøknad -> "Forespørselen mangler søknaden."
    UgyldigSøknad.UkjentSkjemafelt -> "Forespørselen inneholder et ukjent skjemafelt."
    is UgyldigSøknad.KunneIkkeLeseSøknad -> "Kunne ikke lese søknaden."
    is UgyldigSøknad.ValideringFeilet -> feilmeldinger.joinToString("\n")
    UgyldigSøknad.VedleggstypeIkkeStøttet -> "Vedleggstypen støttes ikke."
    UgyldigSøknad.ForStorForespørsel -> "Forespørselen er for stor."
}

private fun UgyldigSøknad.httpStatus(): HttpStatusCode = when (this) {
    UgyldigSøknad.ForStorForespørsel -> HttpStatusCode.PayloadTooLarge

    UgyldigSøknad.IkkeMultipart,
    UgyldigSøknad.ManglerSøknad,
    UgyldigSøknad.UkjentSkjemafelt,
    is UgyldigSøknad.KunneIkkeLeseSøknad,
    is UgyldigSøknad.ValideringFeilet,
    UgyldigSøknad.VedleggstypeIkkeStøttet,
    -> HttpStatusCode.BadRequest
}

fun VedleggValideringsfeil.begrunnelse(): String = when (this) {
    is VedleggValideringsfeil.ForMangeVedlegg ->
        "Søknaden har $antall vedlegg, men kan ha maks $MAKS_ANTALL_VEDLEGG."

    is VedleggValideringsfeil.ForStortVedlegg ->
        "$antall av vedleggene er større enn maksgrensen på $MAKS_FILSTØRRELSE_BYTES bytes."

    is VedleggValideringsfeil.ForStorSamletStørrelse ->
        "Vedleggene er til sammen $samletStørrelse bytes, men kan til sammen være maks $MAKS_TOTAL_FILSTØRRELSE_BYTES bytes."

    VedleggValideringsfeil.PdfKunneIkkeLeses ->
        "Et av vedleggene er ikke en lesbar PDF-fil."

    VedleggValideringsfeil.BildeKunneIkkeLeses ->
        "Et av vedleggene er ikke et lesbart bilde."

    VedleggValideringsfeil.ForStortBilde ->
        "Et av bildevedleggene overskrider maks tillatte dimensjoner ($MAKS_BILDE_BREDDE_ELLER_HØYDE_PIKSLER piksler eller $MAKS_BILDE_PIKSLER piksler totalt)."
}
