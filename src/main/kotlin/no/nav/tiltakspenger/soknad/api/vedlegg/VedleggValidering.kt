package no.nav.tiltakspenger.soknad.api.vedlegg

import arrow.core.Either
import arrow.core.Nel
import arrow.core.left
import arrow.core.right
import arrow.core.toNonEmptyListOrNull
import no.nav.tiltakspenger.soknad.api.util.Detect
import org.apache.pdfbox.Loader

/**
 * Maks størrelse på ett enkelt vedlegg, i bytes.
 * Speiler grensen i søknadsdialogen (tiltakspenger-soknad), og ligger under body-grensen på 10 MiB i tiltakspenger-pdfgenrs, som konverterer bildevedleggene til PDF.
 */
const val MAKS_FILSTØRRELSE_BYTES = 10_000_000

/**
 * Maks antall vedlegg for hele søknaden.
 * Speiler grensen i søknadsdialogen (tiltakspenger-soknad).
 *
 * Grensen gjelder søknaden, ikke det enkelte barnet.
 * Vedleggene er knyttet til hvert barn i søknadsdialogen, men den koblingen sendes ikke hit — `lagFormDataForInnsending` legger dem på som `vedlegg-0`, `vedlegg-1` osv., så det vi mottar er en flat liste.
 */
const val MAKS_ANTALL_VEDLEGG = 10

/**
 * Maks samlet størrelse på alle vedleggene i søknaden.
 * Per fil-grensen alene er ikke nok: maks antall vedlegg à maks filstørrelse ville blitt en multipart-body vi materialiserer i minnet i sin helhet.
 */
const val MAKS_TOTAL_FILSTØRRELSE_BYTES = 50_000_000

/**
 * Hvorfor vedleggene i en søknad ble avvist.
 *
 * [melding] er formulert for å kunne vises til brukeren og logges i vanlig logg, og nevner derfor aldri filnavn — brukeren velger dem selv, og de kan inneholde personopplysninger.
 */
sealed interface VedleggValideringsfeil {
    val melding: String

    data class ForMangeVedlegg(val antall: Int) : VedleggValideringsfeil {
        override val melding = "Søknaden har $antall vedlegg, men kan ha maks $MAKS_ANTALL_VEDLEGG."
    }

    data class ForStortVedlegg(val antall: Int) : VedleggValideringsfeil {
        override val melding = "$antall av vedleggene er større enn maksgrensen på $MAKS_FILSTØRRELSE_BYTES bytes."
    }

    data class ForStorSamletStørrelse(val samletStørrelse: Long) : VedleggValideringsfeil {
        override val melding =
            "Vedleggene er til sammen $samletStørrelse bytes, men kan til sammen være maks $MAKS_TOTAL_FILSTØRRELSE_BYTES bytes."
    }

    data object PdfKunneIkkeLeses : VedleggValideringsfeil {
        override val melding = "Et av vedleggene er ikke en lesbar PDF-fil."
    }
}

/**
 * Validerer vedleggene før søknaden lagres.
 *
 * Valideringen i søknadsdialogen er ikke en sikkerhetsgrense — endepunktet tar imot multipart fra alle med et gyldig token.
 * Uten denne sjekken oppdages problemene først i journalføringsjobben, der brukeren er borte, søknaden allerede er lagret, og en enkelt fil kan stoppe journalføringen for alle andre.
 *
 * Rekkefølgen er bevisst: er noe for stort eller for mange, returnerer vi uten å la pdfbox lese en eneste fil.
 * Vi skal ikke parse innhold vi uansett har bestemt oss for å avvise.
 */
fun List<Vedlegg>.validerVedlegg(): Either<Nel<VedleggValideringsfeil>, Unit> {
    validerStørrelseOgAntall().toNonEmptyListOrNull()?.let { return it.left() }
    return validerPdfer().toNonEmptyListOrNull()?.left() ?: Unit.right()
}

private fun List<Vedlegg>.validerStørrelseOgAntall(): List<VedleggValideringsfeil> = listOfNotNull(
    VedleggValideringsfeil.ForMangeVedlegg(size).takeIf { size > MAKS_ANTALL_VEDLEGG },
    count { it.dokument.size > MAKS_FILSTØRRELSE_BYTES }
        .takeIf { it > 0 }
        ?.let { VedleggValideringsfeil.ForStortVedlegg(it) },
    // Summeres som Long: en request som sprenger grensen grovt ville ellers kunne overflowe Int og se lovlig ut.
    sumOf { it.dokument.size.toLong() }
        .takeIf { it > MAKS_TOTAL_FILSTØRRELSE_BYTES }
        ?.let { VedleggValideringsfeil.ForStorSamletStørrelse(it) },
)

private fun List<Vedlegg>.validerPdfer(): List<VedleggValideringsfeil> =
    filter { it.contentType == Detect.APPLICATON_PDF }.mapNotNull { it.validerPdf() }

/**
 * Sjekker at pdfbox kan lese PDF-en, så en ødelagt fil avvises mens brukeren fortsatt er der, og ikke først i journalføringen.
 * `Either.catch` er grensen mot pdfbox, som kaster på alt fra avkortede filer til ødelagte kryssreferansetabeller.
 */
private fun Vedlegg.validerPdf(): VedleggValideringsfeil? =
    Either.catch { Loader.loadPDF(dokument).close() }.fold(
        { VedleggValideringsfeil.PdfKunneIkkeLeses },
        { null },
    )
