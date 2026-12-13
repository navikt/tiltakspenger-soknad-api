package no.nav.tiltakspenger.soknad.api.person

import no.nav.tiltakspenger.libs.common.fixedClock
import no.nav.tiltakspenger.libs.common.personopplysning.Fnr
import no.nav.tiltakspenger.soknad.api.person.infra.Person
import no.nav.tiltakspenger.soknad.api.person.infra.http.AdressebeskyttelseGradering
import no.nav.tiltakspenger.soknad.api.person.infra.http.EndringsMetadata
import no.nav.tiltakspenger.soknad.api.person.infra.http.ForelderBarnRelasjon
import no.nav.tiltakspenger.soknad.api.person.infra.http.ForelderBarnRelasjonRolle
import no.nav.tiltakspenger.soknad.api.person.infra.routes.BarnDTO
import no.nav.tiltakspenger.soknad.api.testutils.nyttTestFnr
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PersonTest {
    private val dagensDato = LocalDate.now(fixedClock)

    private fun lagForelderBarnRelasjon(id: String?, rolle: ForelderBarnRelasjonRolle): ForelderBarnRelasjon {
        return ForelderBarnRelasjon(
            relatertPersonsIdent = id,
            relatertPersonsRolle = rolle,
            metadata = EndringsMetadata(endringer = emptyList(), master = "FREG"),
            folkeregistermetadata = null,
        )
    }

    private fun mockPerson(
        fnr: Fnr = nyttTestFnr(),
        gradering: AdressebeskyttelseGradering = AdressebeskyttelseGradering.UGRADERT,
        forelderBarnRelasjon: List<ForelderBarnRelasjon> = emptyList(),
        erDød: Boolean = false,
        fornavn: String = "foo",
        fødselsdato: LocalDate = LocalDate.MAX,
        geografiskTilknytning: String? = "1122",
    ): Person {
        return Person(
            fnr = fnr,
            fornavn = fornavn,
            mellomnavn = "baz",
            etternavn = "bar",
            adressebeskyttelseGradering = gradering,
            fødselsdato = fødselsdato,
            forelderBarnRelasjon = forelderBarnRelasjon,
            erDød = erDød,
            geografiskTilknytning = geografiskTilknytning,
        )
    }

    private val testpersonUgradert = mockPerson(gradering = AdressebeskyttelseGradering.UGRADERT)
    private val testpersonFortrolig = mockPerson(gradering = AdressebeskyttelseGradering.FORTROLIG)
    private val testpersonStrengtFortrolig = mockPerson(gradering = AdressebeskyttelseGradering.STRENGT_FORTROLIG)
    private val testpersonStrengtFortroligUtland =
        mockPerson(gradering = AdressebeskyttelseGradering.STRENGT_FORTROLIG_UTLAND)

    private val testpersonMedRelasjoner = mockPerson(
        forelderBarnRelasjon = listOf(
            lagForelderBarnRelasjon(id = "1", rolle = ForelderBarnRelasjonRolle.BARN),
            lagForelderBarnRelasjon(id = "1", rolle = ForelderBarnRelasjonRolle.BARN),
            lagForelderBarnRelasjon(id = null, rolle = ForelderBarnRelasjonRolle.BARN),
            lagForelderBarnRelasjon(id = "2", rolle = ForelderBarnRelasjonRolle.BARN),
            lagForelderBarnRelasjon(id = "3", rolle = ForelderBarnRelasjonRolle.MOR),
            lagForelderBarnRelasjon(id = "4", rolle = ForelderBarnRelasjonRolle.FAR),
            lagForelderBarnRelasjon(id = "5", rolle = ForelderBarnRelasjonRolle.MEDMOR),
        ),
    )

    @Test
    fun `toPersonDTO skal returnere personens navn`() {
        val personDTO = testpersonUgradert.toPersonDTO(dagensDato)
        assertEquals(testpersonUgradert.fornavn, personDTO.fornavn)
        assertEquals(testpersonUgradert.mellomnavn, personDTO.mellomnavn)
        assertEquals(testpersonUgradert.etternavn, personDTO.etternavn)
    }

    @Test
    fun `toBarnDTO skal returnere navn, fødselsdato og fnr på ugradert barn`() {
        val barnDTO = testpersonUgradert.toBarnDTO()
        assertEquals(testpersonUgradert.fnr.verdi, barnDTO.fnr)
        assertEquals(testpersonUgradert.fødselsdato, barnDTO.fødselsdato)
        assertEquals(testpersonUgradert.fornavn, barnDTO.fornavn)
        assertEquals(testpersonUgradert.mellomnavn, barnDTO.mellomnavn)
        assertEquals(testpersonUgradert.etternavn, barnDTO.etternavn)
    }

    @Test
    fun `toBarnDTO skal ikke returnere navn på barn som har AdressebeskyttelseGradering FORTROLIG`() {
        assertUtenNavn(testpersonFortrolig.toBarnDTO(), testpersonFortrolig)
    }

    @Test
    fun `toBarnDTO skal ikke returnere navn på barn som har AdressebeskyttelseGradering STRENGT_FORTROLIG`() {
        assertUtenNavn(testpersonStrengtFortrolig.toBarnDTO(), testpersonStrengtFortrolig)
    }

    @Test
    fun `toBarnDTO skal ikke returnere navn på barn som har AdressebeskyttelseGradering STRENGT_FORTROLIG_UTLAND`() {
        assertUtenNavn(testpersonStrengtFortroligUtland.toBarnDTO(), testpersonStrengtFortroligUtland)
    }

    private fun assertUtenNavn(barnDTO: BarnDTO, barn: Person) {
        assertEquals(barn.fnr.verdi, barnDTO.fnr)
        assertEquals(barn.fødselsdato, barnDTO.fødselsdato)
        assertNull(barnDTO.fornavn)
        assertNull(barnDTO.mellomnavn)
        assertNull(barnDTO.etternavn)
    }

    @Test
    fun `barnsIdenter skal returnere relatertPersonsIdent fra barn forelderBarnRelasjon, og ikke inneholde null eller duplikate verdier`() {
        val barnsIdenter = testpersonMedRelasjoner.barnsIdenter()
        assertTrue(barnsIdenter.size == 2)
        assertTrue(barnsIdenter.distinct().size == 2)
        assertTrue(barnsIdenter.size == 2)
        assertEquals(barnsIdenter[0], "1")
        assertEquals(barnsIdenter[1], "2")
    }

    @Test
    fun `toPersonDTO skal sette harFylt18År = false hvis fødselsdato på personen er mindre enn 18 år tilbake i tid`() {
        val fødselsdatoUnder18År = dagensDato.minusYears(18).plusDays(1)
        val personSomIkkeHarFylt18År = mockPerson(fødselsdato = fødselsdatoUnder18År)
        val harFylt18År = personSomIkkeHarFylt18År.toPersonDTO(dagensDato).harFylt18År
        assertFalse(harFylt18År!!)
    }

    @Test
    fun `toPersonDTO skal sette harFylt18År = true hvis fødselsdato på personen 18 år tilbake i tid`() {
        val fødselsdato18År = dagensDato.minusYears(18)
        val personSomHarFylt18År = mockPerson(fødselsdato = fødselsdato18År)
        val harFylt18År = personSomHarFylt18År.toPersonDTO(dagensDato).harFylt18År
        assertTrue(harFylt18År!!)
    }

    @Test
    fun `erUnder16ÅrPåDato skal kaste når barnet mangler fødselsdato`() {
        val barnUtenFødselsdato = mockPerson().copy(fødselsdato = null)
        assertFailsWith<IllegalStateException> { barnUtenFødselsdato.erUnder16ÅrPåDato(dagensDato) }
    }
}
