package no.nav.tiltakspenger.soknad.api.søknad.validering

import no.nav.tiltakspenger.libs.common.SøknadId
import no.nav.tiltakspenger.libs.common.fixedClock
import no.nav.tiltakspenger.libs.common.nå
import no.nav.tiltakspenger.soknad.api.søknad.Personopplysninger
import no.nav.tiltakspenger.soknad.api.søknad.SpørsmålsbesvarelserDTO
import no.nav.tiltakspenger.soknad.api.søknad.Søknad
import no.nav.tiltakspenger.soknad.api.testutils.nyttTestFødselsnummer

fun søknad(
    spørsmålsbesvarelser: SpørsmålsbesvarelserDTO = spørsmålsbesvarelser(),
    personopplysninger: Personopplysninger = personopplysninger(),
) = Søknad(
    id = SøknadId.random().toString(),
    versjon = "4",
    acr = "Level4",
    spørsmålsbesvarelser = spørsmålsbesvarelser,
    vedleggsnavn = listOf("test.pdf"),
    personopplysninger = personopplysninger,
    innsendingTidspunkt = nå(fixedClock),
)

private fun personopplysninger() =
    Personopplysninger(
        ident = nyttTestFødselsnummer(),
        fornavn = "Test",
        etternavn = "Testesen",
    )
