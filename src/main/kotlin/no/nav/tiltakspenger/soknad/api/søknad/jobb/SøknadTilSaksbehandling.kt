package no.nav.tiltakspenger.soknad.api.søknad.jobb

import no.nav.tiltakspenger.libs.common.JournalpostId
import no.nav.tiltakspenger.libs.common.SøknadId
import no.nav.tiltakspenger.soknad.api.søknad.Søknad

/** Det sendejobben trenger for å sende én journalført søknad til saksbehandling-api. */
data class SøknadTilSaksbehandling(
    val id: SøknadId,
    val søknad: Søknad,
    val journalpostId: JournalpostId,
    val saksnummer: String,
)
