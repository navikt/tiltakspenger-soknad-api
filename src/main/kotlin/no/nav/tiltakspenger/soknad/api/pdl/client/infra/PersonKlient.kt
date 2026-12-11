package no.nav.tiltakspenger.soknad.api.pdl.client.infra

import arrow.core.Either
import arrow.core.Nel
import no.nav.tiltakspenger.soknad.api.pdl.client.KanIkkeHentePerson
import no.nav.tiltakspenger.soknad.api.pdl.client.dto.infra.SøkerRespons
import no.nav.tiltakspenger.soknad.api.pdl.client.dto.infra.SøkersBarnRespons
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
