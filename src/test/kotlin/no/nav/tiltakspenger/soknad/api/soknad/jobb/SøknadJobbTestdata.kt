package no.nav.tiltakspenger.soknad.api.soknad.jobb

import no.nav.tiltakspenger.libs.common.JournalpostId
import no.nav.tiltakspenger.libs.common.fixedClock
import no.nav.tiltakspenger.libs.common.nå
import no.nav.tiltakspenger.soknad.api.soknad.MottattSøknad
import no.nav.tiltakspenger.soknad.api.soknad.validering.søknad
import no.nav.tiltakspenger.soknad.api.testutils.TestApplicationContext
import no.nav.tiltakspenger.soknad.api.testutils.enkelPdf
import no.nav.tiltakspenger.soknad.api.testutils.søkerRespons
import no.nav.tiltakspenger.soknad.api.util.genererMottattSøknadForTest
import no.nav.tiltakspenger.soknad.api.vedlegg.Vedlegg

fun TestApplicationContext.medSøknad(søknad: MottattSøknad): MottattSøknad {
    søknadRepo.lagre(søknad)
    return søknad
}

fun TestApplicationContext.medArenasøknad(søknad: MottattSøknad): MottattSøknad {
    søknadRepo.lagreSomArenasøknad(søknad)
    return søknad
}

fun tpSøknad(
    saksnummer: String? = null,
    vedlegg: List<Vedlegg> = emptyList(),
) = genererMottattSøknadForTest(
    opprettet = nå(fixedClock),
    saksnummer = saksnummer,
    vedlegg = vedlegg,
)

fun arenaSøknad(vedlegg: List<Vedlegg> = emptyList()) = genererMottattSøknadForTest(
    opprettet = nå(fixedClock),
    saksnummer = null,
    vedlegg = vedlegg,
)

fun TestApplicationContext.køJournalføringOk(journalpostferdigstilt: Boolean = true) {
    pdlTransport.leggIKøJson(søkerRespons(fornavn = "Fornavn", mellomnavn = "Mellomnavn", etternavn = "Etternavn"))
    pdfTransport.leggIKøBytes(enkelPdf(), contentType = "application/pdf")
    dokarkivTransport.leggIKøJson("""{"journalpostId":"15","journalpostferdigstilt":$journalpostferdigstilt}""")
}

fun journalførtTpSøknad(saksnummer: String): MottattSøknad {
    val opprettet = nå(fixedClock)
    return tpSøknad(saksnummer = saksnummer).copy(
        søknad = søknad(),
        journalpostId = JournalpostId("15"),
        journalført = opprettet,
    )
}
