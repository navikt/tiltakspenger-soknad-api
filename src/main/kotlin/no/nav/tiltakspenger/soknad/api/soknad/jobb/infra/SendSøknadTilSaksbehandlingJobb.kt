package no.nav.tiltakspenger.soknad.api.soknad.jobb.infra

import arrow.core.Either
import arrow.core.getOrElse
import io.github.oshai.kotlinlogging.KotlinLogging
import no.nav.tiltakspenger.libs.common.CorrelationId
import no.nav.tiltakspenger.libs.common.SøknadId
import no.nav.tiltakspenger.libs.common.nå
import no.nav.tiltakspenger.libs.httpklient.loggFeil
import no.nav.tiltakspenger.libs.jobber.TaskResultat
import no.nav.tiltakspenger.libs.jobber.tilSamletResultat
import no.nav.tiltakspenger.libs.logging.Sikkerlogg
import no.nav.tiltakspenger.soknad.api.saksbehandlingApi.infra.SaksbehandlingKlient
import no.nav.tiltakspenger.soknad.api.saksbehandlingApi.søknadMapper
import no.nav.tiltakspenger.soknad.api.soknad.SøknadRepo
import java.time.Clock

/**
 * Sender journalførte søknader til saksbehandling-api fra en kø som bare henter søknads-id-er.
 * En feil stopper bare den ene søknaden, som prøves igjen neste kjøring.
 */
class SendSøknadTilSaksbehandlingJobb(
    private val søknadRepo: SøknadRepo,
    private val saksbehandlingKlient: SaksbehandlingKlient,
    private val clock: Clock,
    private val sikkerlogg: Sikkerlogg,
) {
    private val log = KotlinLogging.logger {}

    suspend fun kjør(correlationId: CorrelationId): TaskResultat =
        søknadRepo.hentIderTilSaksbehandling()
            .map { søknadId -> send(søknadId, correlationId) }
            .tilSamletResultat()

    suspend fun send(søknadId: SøknadId, correlationId: CorrelationId): TaskResultat = Either.catch {
        val søknad = søknadRepo.hentTilSaksbehandling(søknadId) ?: return TaskResultat.IngenArbeid
        val sendtTilSaksbehandling = nå(clock)
        saksbehandlingKlient.sendSøknad(
            søknadDTO = søknadMapper(
                søknad = søknad.søknad,
                jounalpostId = søknad.journalpostId,
                saksnummer = søknad.saksnummer,
            ),
            correlationId = correlationId,
        ).getOrElse { feil ->
            feil.loggFeil(
                logger = log,
                operasjon = "sending av søknad til saksbehandling-api",
                kontekst = "SendSøknadTilSaksbehandlingJobb: søknadId $søknadId, saksnummer ${søknad.saksnummer}. Denne vil prøves på nytt.",
                sikkerlogg = sikkerlogg,
            )
            return TaskResultat.Feilet
        }
        log.info { "SendSøknadTilSaksbehandlingJobb: Søknad $søknadId med saksnummer ${søknad.saksnummer} er sendt til saksbehandling-api - prøver å lagre utsendingstidspunktet" }
        søknadRepo.markerSendtTilSaksbehandling(søknadId, sendtTilSaksbehandling)
        log.info { "SendSøknadTilSaksbehandlingJobb: Oppdatert utsendingstidspunktet til $sendtTilSaksbehandling for søknad $søknadId" }
        TaskResultat.Ferdig
    }.getOrElse {
        log.error(it) { "SendSøknadTilSaksbehandlingJobb: Uventet feil for søknad $søknadId. Prøves igjen neste kjøring." }
        TaskResultat.Feilet
    }
}
