package no.nav.tiltakspenger.soknad.api.tiltak

import java.time.LocalDate

data class Deltakelsesperiode(
    val fra: LocalDate?,
    val til: LocalDate?,
)
