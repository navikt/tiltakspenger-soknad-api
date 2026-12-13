package no.nav.tiltakspenger.soknad.api.saksbehandling.infra.http

import no.nav.tiltakspenger.libs.common.JournalpostId
import no.nav.tiltakspenger.libs.soknad.BarnetilleggDTO
import no.nav.tiltakspenger.libs.soknad.FraOgMedDatoSpmDTO
import no.nav.tiltakspenger.libs.soknad.JaNeiSpmDTO
import no.nav.tiltakspenger.libs.soknad.OppholdsstedDTO
import no.nav.tiltakspenger.libs.soknad.PeriodeSpmDTO
import no.nav.tiltakspenger.libs.soknad.PersonopplysningerDTO
import no.nav.tiltakspenger.libs.soknad.SpmSvarDTO.Ja
import no.nav.tiltakspenger.libs.soknad.SpmSvarDTO.Nei
import no.nav.tiltakspenger.libs.soknad.SøknadDTO
import no.nav.tiltakspenger.libs.soknad.SøknadsTiltakDTO
import no.nav.tiltakspenger.soknad.api.søknad.Alderspensjon
import no.nav.tiltakspenger.soknad.api.søknad.Gjenlevendepensjon
import no.nav.tiltakspenger.soknad.api.søknad.Jobbsjansen
import no.nav.tiltakspenger.soknad.api.søknad.Oppholdssted
import no.nav.tiltakspenger.soknad.api.søknad.Pensjonsordning
import no.nav.tiltakspenger.soknad.api.søknad.Periode
import no.nav.tiltakspenger.soknad.api.søknad.Supplerendestønadflyktninger
import no.nav.tiltakspenger.soknad.api.søknad.Supplerendestønadover67
import no.nav.tiltakspenger.soknad.api.søknad.Søknad
import java.time.LocalDate

fun søknadMapper(
    søknad: Søknad,
    jounalpostId: JournalpostId,
    saksnummer: String,
): SøknadDTO {
    val soknad = if (!søknad.spørsmålsbesvarelser.mottarAndreUtbetalinger) {
        søknad.copy(
            spørsmålsbesvarelser = søknad.spørsmålsbesvarelser.copy(
                gjenlevendepensjon = Gjenlevendepensjon(false, null),
                alderspensjon = Alderspensjon(false, null),
                supplerendestønadflyktninger = Supplerendestønadflyktninger(false, null),
                supplerendestønadover67 = Supplerendestønadover67(false, null),
                jobbsjansen = Jobbsjansen(false, null),
                pensjonsordning = Pensjonsordning(false, null),
            ),
        )
    } else {
        søknad
    }

    return SøknadDTO(
        søknadId = soknad.id,
        versjon = soknad.versjon,
        journalpostId = jounalpostId.toString(),
        personopplysninger = PersonopplysningerDTO(
            ident = soknad.personopplysninger.ident,
            fornavn = soknad.personopplysninger.fornavn,
            etternavn = soknad.personopplysninger.etternavn,
        ),
        tiltak = SøknadsTiltakDTO(
            id = soknad.spørsmålsbesvarelser.tiltak.aktivitetId,
            deltakelseFom = soknad.spørsmålsbesvarelser.tiltak.periode.fra,
            deltakelseTom = soknad.spørsmålsbesvarelser.tiltak.periode.til,
            arrangør = soknad.spørsmålsbesvarelser.tiltak.arrangør,
            typeKode = soknad.spørsmålsbesvarelser.tiltak.type,
            typeNavn = soknad.spørsmålsbesvarelser.tiltak.typeNavn,
            visningsnavn = soknad.spørsmålsbesvarelser.tiltak.visningsnavn,
        ),
        barnetilleggPdl = soknad.spørsmålsbesvarelser.barnetillegg.registrerteBarnSøktBarnetilleggFor.map {
            BarnetilleggDTO(
                fnr = it.fnr,
                fødselsdato = it.fødselsdato,
                fornavn = it.fornavn,
                mellomnavn = it.mellomnavn,
                etternavn = it.etternavn,
                oppholderSegIEØS = JaNeiSpmDTO(
                    svar = if (it.oppholdInnenforEøs) Ja else Nei,
                ),
                oppholdssted = it.oppholdssted?.toDTO(),
            )
        },
        barnetilleggManuelle = soknad.spørsmålsbesvarelser.barnetillegg.manueltRegistrerteBarnSøktBarnetilleggFor.map {
            BarnetilleggDTO(
                fnr = null,
                fødselsdato = it.fødselsdato,
                fornavn = it.fornavn,
                mellomnavn = it.mellomnavn,
                etternavn = it.etternavn,
                oppholderSegIEØS = JaNeiSpmDTO(
                    svar = if (it.oppholdInnenforEøs) Ja else Nei,
                ),
                oppholdssted = it.oppholdssted?.toDTO(),
            )
        },
        harSøktOmBarnetillegg = soknad.spørsmålsbesvarelser.barnetillegg.søkerOmBarnetillegg?.let {
            JaNeiSpmDTO(svar = if (it) Ja else Nei)
        },
        vedlegg = søknad.vedleggsnavn.size,
        kvp = mapPeriodeSpm(
            mottar = soknad.spørsmålsbesvarelser.kvalifiseringsprogram.deltar,
            periode = soknad.spørsmålsbesvarelser.kvalifiseringsprogram.periode,
        ),
        intro = mapPeriodeSpm(
            mottar = soknad.spørsmålsbesvarelser.introduksjonsprogram.deltar,
            periode = soknad.spørsmålsbesvarelser.introduksjonsprogram.periode,
        ),
        institusjon = mapPeriodeSpm(
            mottar = soknad.spørsmålsbesvarelser.institusjonsopphold.borPåInstitusjon,
            periode = soknad.spørsmålsbesvarelser.institusjonsopphold.periode,
        ),
        etterlønn = JaNeiSpmDTO(
            svar = if (soknad.spørsmålsbesvarelser.etterlønn.mottar) Ja else Nei,
        ),
        gjenlevendepensjon = mapPeriodeSpm(
            mottar = soknad.spørsmålsbesvarelser.gjenlevendepensjon.mottar!!,
            periode = soknad.spørsmålsbesvarelser.gjenlevendepensjon.periode,
        ),
        alderspensjon = mapFraOgMedSpm(
            mottar = soknad.spørsmålsbesvarelser.alderspensjon.mottar!!,
            fraDato = soknad.spørsmålsbesvarelser.alderspensjon.fraDato,
        ),
        sykepenger = mapPeriodeSpm(
            mottar = soknad.spørsmålsbesvarelser.sykepenger.mottar,
            periode = soknad.spørsmålsbesvarelser.sykepenger.periode,
        ),
        supplerendeStønadAlder = mapPeriodeSpm(
            mottar = soknad.spørsmålsbesvarelser.supplerendestønadover67.mottar!!,
            periode = soknad.spørsmålsbesvarelser.supplerendestønadover67.periode,
        ),
        supplerendeStønadFlyktning = mapPeriodeSpm(
            mottar = soknad.spørsmålsbesvarelser.supplerendestønadflyktninger.mottar!!,
            periode = soknad.spørsmålsbesvarelser.supplerendestønadflyktninger.periode,
        ),
        jobbsjansen = mapPeriodeSpm(
            mottar = soknad.spørsmålsbesvarelser.jobbsjansen.mottar!!,
            periode = soknad.spørsmålsbesvarelser.jobbsjansen.periode,
        ),
        trygdOgPensjon = mapPeriodeSpm(
            mottar = soknad.spørsmålsbesvarelser.pensjonsordning.mottar!!,
            periode = soknad.spørsmålsbesvarelser.pensjonsordning.periode,
        ),
        opprettet = soknad.innsendingTidspunkt,
        saksnummer = saksnummer,
    )
}

private fun Oppholdssted.toDTO(): OppholdsstedDTO =
    when (this) {
        Oppholdssted.NORGE -> OppholdsstedDTO.NORGE
        Oppholdssted.ANNET_EØS_LAND -> OppholdsstedDTO.ANNET_EØS_LAND
        Oppholdssted.IKKE_EØS_LAND -> OppholdsstedDTO.IKKE_EØS_LAND
    }

private fun mapPeriodeSpm(mottar: Boolean, periode: Periode?) =
    if (mottar) {
        PeriodeSpmDTO(
            svar = Ja,
            fom = periode?.fra,
            tom = periode?.til,
        )
    } else {
        PeriodeSpmDTO(
            svar = Nei,
            fom = null,
            tom = null,
        )
    }

private fun mapFraOgMedSpm(mottar: Boolean, fraDato: LocalDate?) =
    if (mottar) {
        FraOgMedDatoSpmDTO(
            svar = Ja,
            fom = fraDato,
        )
    } else {
        FraOgMedDatoSpmDTO(
            svar = Nei,
            fom = null,
        )
    }
