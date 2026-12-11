package no.nav.tiltakspenger.soknad.api.pdl.client.dto.infra

import io.ktor.util.toUpperCasePreservingASCIIRules
import no.nav.tiltakspenger.libs.common.personopplysning.Fnr
import no.nav.tiltakspenger.soknad.api.pdl.Adressebeskyttelse
import no.nav.tiltakspenger.soknad.api.pdl.avklarGradering
import no.nav.tiltakspenger.soknad.api.pdl.client.dto.Dødsfall
import no.nav.tiltakspenger.soknad.api.pdl.client.dto.ForelderBarnRelasjon
import no.nav.tiltakspenger.soknad.api.pdl.client.dto.Fødsel
import no.nav.tiltakspenger.soknad.api.pdl.client.dto.Navn
import no.nav.tiltakspenger.soknad.api.pdl.client.dto.avklarFødsel
import no.nav.tiltakspenger.soknad.api.pdl.client.dto.avklarNavn
import no.nav.tiltakspenger.soknad.api.pdl.infra.Person

data class SøkerFraPDL(
    val navn: List<Navn>,
    val adressebeskyttelse: List<Adressebeskyttelse>,
    val foedselsdato: List<Fødsel>,
    val forelderBarnRelasjon: List<ForelderBarnRelasjon>,
    val doedsfall: List<Dødsfall>,
)

data class GeografiskTilknytning(
    val gtType: String,
    val gtKommune: String?,
    val gtBydel: String?,
    val gtLand: String?,
) {
    fun getGT(): String? =
        when (gtType.toUpperCasePreservingASCIIRules()) {
            "KOMMUNE" -> gtKommune
            "BYDEL" -> gtBydel
            "UTLAND" -> gtLand
            "UDEFINERT" -> gtType
            else -> null
        }
}

data class SøkerRespons(
    val hentPerson: SøkerFraPDL?,
    val hentGeografiskTilknytning: GeografiskTilknytning?,
) {
    fun toPerson(fnr: Fnr): Person {
        val person = hentPerson ?: throw IllegalStateException("Fant ikke personen")
        val navn = avklarNavn(person.navn)
        val fødsel = avklarFødsel(person.foedselsdato)
        if (person.doedsfall.isNotEmpty()) {
            throw IllegalStateException("Søker er registrert som død i PDL")
        }
        val adressebeskyttelseGradering = avklarGradering(person.adressebeskyttelse)
        return Person(
            fnr = fnr,
            fornavn = navn.fornavn,
            mellomnavn = navn.mellomnavn,
            etternavn = navn.etternavn,
            fødselsdato = fødsel.foedselsdato,
            forelderBarnRelasjon = person.forelderBarnRelasjon,
            adressebeskyttelseGradering = adressebeskyttelseGradering,
            erDød = false,
            geografiskTilknytning = hentGeografiskTilknytning?.getGT(),
        )
    }
}
