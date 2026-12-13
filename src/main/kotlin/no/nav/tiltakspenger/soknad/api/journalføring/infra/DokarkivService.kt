package no.nav.tiltakspenger.soknad.api.journalføring.infra

import arrow.core.Either
import no.nav.tiltakspenger.libs.common.JournalpostId
import no.nav.tiltakspenger.soknad.api.journalføring.KunneIkkeJournalføre
import no.nav.tiltakspenger.soknad.api.journalføring.infra.http.JournalpostRequest
import no.nav.tiltakspenger.soknad.api.søknad.Søknad
import no.nav.tiltakspenger.soknad.api.vedlegg.Vedlegg

class DokarkivService(
    private val journalpostKlient: JournalpostKlient,
) {
    suspend fun sendPdfTilDokarkiv(
        pdf: ByteArray,
        søknad: Søknad,
        fnr: String,
        vedlegg: List<Vedlegg>,
        callId: String,
        saksnummer: String,
        pdfgenrs: Boolean = false,
    ): Either<KunneIkkeJournalføre, JournalpostId> {
        val journalpost = JournalpostRequest.from(
            fnr = fnr,
            søknad = søknad,
            pdf = pdf,
            vedlegg = vedlegg,
            saksnummer = saksnummer,
            pdfgenrs = pdfgenrs,
        )
        return journalpostKlient.opprettJournalpost(journalpost, callId)
    }
}
