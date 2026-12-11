package no.nav.tiltakspenger.soknad.api.saksbehandlingApi.infra

import arrow.core.Either
import no.nav.tiltakspenger.libs.common.CorrelationId
import no.nav.tiltakspenger.libs.common.personopplysning.Fnr
import no.nav.tiltakspenger.libs.httpklient.HttpKlientError
import no.nav.tiltakspenger.libs.soknad.SøknadDTO
/**
 * Porten mot tiltakspenger-saksbehandling-api.
 * [SaksbehandlingApiKlient] er implementasjonen i drift; lokal kjøring bruker en fake.
 */
interface SaksbehandlingKlient {
    suspend fun sendSøknad(
        søknadDTO: SøknadDTO,
        correlationId: CorrelationId,
    ): Either<HttpKlientError, Unit>

    /**
     * Kaller POST /saksnummer i saksbehandling-api, som slår opp saken til personen på fnr og oppretter en ny sak med nytt saksnummer hvis den ikke finnes.
     * Returnerer saksnummeret til saken.
     * Navnet sier sak fordi det er saken som opprettes, ikke bare et nummer.
     */
    suspend fun hentEllerOpprettSak(
        fnr: Fnr,
        correlationId: CorrelationId,
    ): Either<HttpKlientError, String>
}
