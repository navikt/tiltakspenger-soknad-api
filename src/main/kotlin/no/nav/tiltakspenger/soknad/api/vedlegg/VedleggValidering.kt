package no.nav.tiltakspenger.soknad.api.vedlegg

import arrow.core.Either
import arrow.core.Nel
import arrow.core.left
import arrow.core.right
import arrow.core.toNonEmptyListOrNull

private const val APPLICATION_PDF = "application/pdf"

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
 * Maks størrelse på hele forespørselen mot søknadsruta, i bytes.
 * Vedleggene får være [MAKS_TOTAL_FILSTØRRELSE_BYTES] til sammen, og den siste megabyten gir plass til søknaden og multipart-overheaden.
 * Grensen settes med `RequestBodyLimit`, så en for stor forespørsel avvises før vi leser den inn i minnet.
 */
const val MAKS_FORESPØRSEL_BYTES = MAKS_TOTAL_FILSTØRRELSE_BYTES + 1_000_000L

/**
 * Validerer vedleggene før søknaden lagres.
 *
 * Valideringen i søknadsdialogen er ikke en sikkerhetsgrense — endepunktet tar imot multipart fra alle med et gyldig token.
 * Uten denne sjekken oppdages problemene først i journalføringsjobben, der brukeren er borte, søknaden allerede er lagret, og en enkelt fil kan stoppe journalføringen for alle andre.
 *
 * Rekkefølgen er bevisst: er noe for stort eller for mange, returnerer vi uten å la PDF-leseren røre en eneste fil.
 * Vi skal ikke parse innhold vi uansett har bestemt oss for å avvise.
 */
fun List<Vedlegg>.validerVedlegg(erLesbarPdf: (ByteArray) -> Boolean): Either<Nel<VedleggValideringsfeil>, Unit> {
    validerStørrelseOgAntall().toNonEmptyListOrNull()?.let { return it.left() }
    return validerPdfer(erLesbarPdf).toNonEmptyListOrNull()?.left() ?: Unit.right()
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

private fun List<Vedlegg>.validerPdfer(erLesbarPdf: (ByteArray) -> Boolean): List<VedleggValideringsfeil> =
    filter { it.contentType == APPLICATION_PDF }
        .filterNot { erLesbarPdf(it.dokument) }
        .map { VedleggValideringsfeil.PdfKunneIkkeLeses }
