package no.nav.tiltakspenger.soknad.api.soknad.jobb.infra

import arrow.core.Either
import arrow.core.getOrElse
import io.github.oshai.kotlinlogging.KotlinLogging
import no.nav.tiltakspenger.libs.common.CorrelationId
import no.nav.tiltakspenger.libs.common.SøknadId
import no.nav.tiltakspenger.libs.httpklient.loggFeil
import no.nav.tiltakspenger.libs.jobber.TaskResultat
import no.nav.tiltakspenger.libs.jobber.tilSamletResultat
import no.nav.tiltakspenger.libs.logging.Sikkerlogg
import no.nav.tiltakspenger.soknad.api.saksbehandlingApi.infra.SaksbehandlingKlient
import no.nav.tiltakspenger.soknad.api.soknad.SøknadRepo

/**
 * Knytter mottatte søknader til personens sak i saksbehandling-api ved å lagre saksnummeret på søknaden.
 * Saken opprettes om nødvendig.
 * Dette må skje før journalføring, fordi journalposten trenger saksnummeret.
 */
class KnyttSøknadTilSakJobb(
    private val søknadRepo: SøknadRepo,
    private val saksbehandlingKlient: SaksbehandlingKlient,
    private val sikkerlogg: Sikkerlogg,
) {
    private val log = KotlinLogging.logger {}

    suspend fun kjør(correlationId: CorrelationId): TaskResultat =
        søknadRepo.hentIderUtenSaksnummer()
            .map { søknadId -> knyttTilSak(søknadId, correlationId) }
            .tilSamletResultat()

    suspend fun knyttTilSak(søknadId: SøknadId, correlationId: CorrelationId): TaskResultat = Either.catch {
        val søknad = søknadRepo.hentUtenSaksnummer(søknadId) ?: return TaskResultat.IngenArbeid
        log.info { "KnyttSøknadTilSakJobb: Henter eller oppretter sak for søknad $søknadId" }
        val saksnummer = saksbehandlingKlient.hentEllerOpprettSak(søknad.fnr, correlationId).getOrElse { feil ->
            feil.loggFeil(log, "henting eller opprettelse av sak", "KnyttSøknadTilSakJobb: søknadId $søknadId", sikkerlogg)
            return TaskResultat.Feilet
        }
        søknadRepo.lagreSaksnummer(søknadId, saksnummer)
        log.info { "KnyttSøknadTilSakJobb: Lagret saksnummer $saksnummer for søknad $søknadId" }
        TaskResultat.Ferdig
    }.getOrElse {
        log.error(it) { "KnyttSøknadTilSakJobb: Uventet feil for søknad $søknadId. Prøves igjen neste kjøring." }
        TaskResultat.Feilet
    }
}
