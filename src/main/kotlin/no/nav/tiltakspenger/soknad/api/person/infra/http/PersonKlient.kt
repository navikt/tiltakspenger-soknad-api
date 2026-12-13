package no.nav.tiltakspenger.soknad.api.person.infra.http

import arrow.core.Either
import arrow.core.Nel
import no.nav.tiltakspenger.soknad.api.person.KanIkkeHentePerson
import no.nav.tiltakspenger.soknad.api.person.infra.http.SøkerRespons
import no.nav.tiltakspenger.soknad.api.person.infra.http.SøkersBarnRespons
/**
 * Porten mot PDL.
 * [PdlClient] er implementasjonen i drift; lokal kjøring bruker en fake.
 */
interface PersonKlient {
    suspend fun fetchBarn(identer: Nel<String>): Either<KanIkkeHentePerson, SøkersBarnRespons>

    suspend fun fetchSøker(
        fødselsnummer: String,
        subjectToken: String,
    ): Either<KanIkkeHentePerson, SøkerRespons>

    suspend fun fetchSøkerSystembruker(fødselsnummer: String): Either<KanIkkeHentePerson, SøkerRespons>
}
