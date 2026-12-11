package no.nav.tiltakspenger.soknad.api.dokarkiv.infra

import arrow.core.Either
import no.nav.tiltakspenger.libs.common.JournalpostId
import no.nav.tiltakspenger.soknad.api.dokarkiv.KunneIkkeJournalføre

/**
 * Porten mot dokarkiv (joark).
 * [DokarkivClient] er implementasjonen i drift; lokal kjøring bruker en fake.
 */
interface JournalpostKlient {
    suspend fun opprettJournalpost(
        request: JournalpostRequest,
        callId: String,
    ): Either<KunneIkkeJournalføre, JournalpostId>
}
