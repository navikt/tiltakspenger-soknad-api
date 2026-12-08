package no.nav.tiltakspenger.soknad.api.soknad.jobb

import no.nav.tiltakspenger.libs.common.SøknadId
import no.nav.tiltakspenger.libs.common.personopplysning.Fnr
import no.nav.tiltakspenger.soknad.api.soknad.SpørsmålsbesvarelserDTO
import no.nav.tiltakspenger.soknad.api.vedlegg.Vedlegg
import java.time.LocalDateTime

/**
 * Det journalføringsjobben trenger for å journalføre én søknad.
 * Bare søknader med saksnummer journalføres.
 */
data class SøknadTilJournalføring(
    val id: SøknadId,
    val fnr: Fnr,
    val acr: String,
    val opprettet: LocalDateTime,
    val spørsmålsbesvarelser: SpørsmålsbesvarelserDTO,
    val vedlegg: List<Vedlegg>,
    val saksnummer: String,
) {
    init {
        require(saksnummer.isNotEmpty()) { "Søknad $id har tomt saksnummer og kan ikke journalføres" }
    }
}
