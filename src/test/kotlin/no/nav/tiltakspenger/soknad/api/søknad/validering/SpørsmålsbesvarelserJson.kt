package no.nav.tiltakspenger.soknad.api.søknad.validering

import no.nav.tiltakspenger.libs.json.objectMapper
import no.nav.tiltakspenger.soknad.api.søknad.Alderspensjon
import no.nav.tiltakspenger.soknad.api.søknad.Barnetillegg
import no.nav.tiltakspenger.soknad.api.søknad.Etterlønn
import no.nav.tiltakspenger.soknad.api.søknad.Gjenlevendepensjon
import no.nav.tiltakspenger.soknad.api.søknad.Institusjonsopphold
import no.nav.tiltakspenger.soknad.api.søknad.Introduksjonsprogram
import no.nav.tiltakspenger.soknad.api.søknad.Jobbsjansen
import no.nav.tiltakspenger.soknad.api.søknad.Kvalifiseringsprogram
import no.nav.tiltakspenger.soknad.api.søknad.ManueltRegistrertBarn
import no.nav.tiltakspenger.soknad.api.søknad.Pensjonsordning
import no.nav.tiltakspenger.soknad.api.søknad.Periode
import no.nav.tiltakspenger.soknad.api.søknad.RegistrertBarn
import no.nav.tiltakspenger.soknad.api.søknad.SpørsmålsbesvarelserDTO
import no.nav.tiltakspenger.soknad.api.søknad.Supplerendestønadflyktninger
import no.nav.tiltakspenger.soknad.api.søknad.Supplerendestønadover67
import no.nav.tiltakspenger.soknad.api.søknad.Sykepenger
import no.nav.tiltakspenger.soknad.api.søknad.Tiltak
import no.nav.tiltakspenger.soknad.api.testutils.nyttTestFødselsnummer
import java.time.LocalDate
import java.util.UUID

fun Any.toJsonString(): String = objectMapper.writeValueAsString(this)

fun defaultPeriode() = Periode(
    fra = LocalDate.of(2025, 1, 1),
    til = LocalDate.of(2025, 1, 1),
)

fun tiltak(
    aktivitetId: String = "123",
    periode: Periode = defaultPeriode(),
) = Tiltak(
    aktivitetId = aktivitetId,
    periode = periode,
    arrangør = "test",
    type = "test",
    typeNavn = "test",
    arenaRegistrertPeriode = null,
    gjennomforingId = UUID.randomUUID().toString(),
    visningsnavn = "Tiltakstype hos Arrangør",
)

fun spørsmålsbesvarelser(
    tiltak: Tiltak = tiltak(),
    barnetillegg: Barnetillegg = barnetillegg(),
    institusjonsopphold: Institusjonsopphold = institusjonsopphold(),
    introduksjonsprogram: Introduksjonsprogram = introduksjonsprogram(),
    kvalifiseringsprogram: Kvalifiseringsprogram = kvalifiseringsprogram(),
    pensjonsordning: Pensjonsordning = pensjonsordning(),
    mottarAndreUtbetalinger: Boolean = true,
    sykepenger: Sykepenger = sykepenger(),
    gjenlevendepensjon: Gjenlevendepensjon = gjenlevendepensjon(),
    alderspensjon: Alderspensjon = alderspensjon(),
    supplerendestønadover67: Supplerendestønadover67 = supplerendestønadover67år(),
    supplerendestønadflyktninger: Supplerendestønadflyktninger = supplerendestønadflyktninger(),
    etterlønn: Etterlønn = etterlønn(),
    jobbsjansen: Jobbsjansen = jobbsjansen(),
    harBekreftetAlleOpplysninger: Boolean = true,
    harBekreftetÅSvareSåGodtManKan: Boolean = true,
): SpørsmålsbesvarelserDTO = SpørsmålsbesvarelserDTO(
    tiltak = tiltak,
    barnetillegg = barnetillegg,
    institusjonsopphold = institusjonsopphold,
    introduksjonsprogram = introduksjonsprogram,
    kvalifiseringsprogram = kvalifiseringsprogram,
    pensjonsordning = pensjonsordning,
    mottarAndreUtbetalinger = mottarAndreUtbetalinger,
    sykepenger = sykepenger,
    gjenlevendepensjon = gjenlevendepensjon,
    alderspensjon = alderspensjon,
    supplerendestønadover67 = supplerendestønadover67,
    supplerendestønadflyktninger = supplerendestønadflyktninger,
    etterlønn = etterlønn,
    jobbsjansen = jobbsjansen,
    harBekreftetAlleOpplysninger = harBekreftetAlleOpplysninger,
    harBekreftetÅSvareSåGodtManKan = harBekreftetÅSvareSåGodtManKan,
)

fun barnetillegg(
    manueltRegistrerteBarnSøktBarnetilleggFor: List<ManueltRegistrertBarn> = listOf(
        ManueltRegistrertBarn(
            fornavn = "Test",
            mellomnavn = "Test",
            etternavn = "Test",
            fødselsdato = LocalDate.of(2023, 1, 1),
            oppholdInnenforEøs = true,
            oppholdssted = null,
        ),
    ),
    registrerteBarnSøktBarnetilleggFor: List<RegistrertBarn> = listOf(
        RegistrertBarn(
            fnr = nyttTestFødselsnummer(),
            fornavn = "Test",
            fødselsdato = LocalDate.of(2023, 1, 1),
            etternavn = "Testesen",
            mellomnavn = "Test",
            oppholdInnenforEøs = true,
            oppholdssted = null,
        ),
    ),
    søkerOmBarnetillegg: Boolean? = null,
): Barnetillegg = Barnetillegg(
    manueltRegistrerteBarnSøktBarnetilleggFor = manueltRegistrerteBarnSøktBarnetilleggFor,
    registrerteBarnSøktBarnetilleggFor = registrerteBarnSøktBarnetilleggFor,
    søkerOmBarnetillegg = søkerOmBarnetillegg,
)

private fun etterlønn(): Etterlønn = Etterlønn(mottar = true)

private fun institusjonsopphold() = Institusjonsopphold(
    borPåInstitusjon = true,
    periode = defaultPeriode(),
)

private fun introduksjonsprogram() = Introduksjonsprogram(
    deltar = true,
    periode = defaultPeriode(),
)

private fun kvalifiseringsprogram() =
    Kvalifiseringsprogram(
        deltar = true,
        periode = defaultPeriode(),
    )

private fun sykepenger() =
    Sykepenger(
        mottar = true,
        periode = defaultPeriode(),
    )

private fun gjenlevendepensjon() =
    Gjenlevendepensjon(
        mottar = true,
        periode = defaultPeriode(),
    )

private fun supplerendestønadover67år() =
    Supplerendestønadover67(
        mottar = true,
        periode = defaultPeriode(),
    )

private fun supplerendestønadflyktninger() =
    Supplerendestønadflyktninger(
        mottar = true,
        periode = defaultPeriode(),
    )

private fun jobbsjansen() =
    Jobbsjansen(
        mottar = true,
        periode = defaultPeriode(),
    )

private fun alderspensjon() =
    Alderspensjon(
        mottar = true,
        fraDato = LocalDate.of(2025, 1, 1),
    )

private fun pensjonsordning() =
    Pensjonsordning(
        mottar = true,
        periode = defaultPeriode(),
    )
