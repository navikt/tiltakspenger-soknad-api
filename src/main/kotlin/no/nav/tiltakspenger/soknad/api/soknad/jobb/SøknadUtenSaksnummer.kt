package no.nav.tiltakspenger.soknad.api.soknad.jobb

import no.nav.tiltakspenger.libs.common.SøknadId
import no.nav.tiltakspenger.libs.common.personopplysning.Fnr

/** Det saksnummerjobben trenger for å hente eller opprette saksnummer for én søknad. */
data class SøknadUtenSaksnummer(
    val id: SøknadId,
    val fnr: Fnr,
)
