package no.nav.tiltakspenger.soknad.api.vedlegg.infra.validering

import arrow.core.Either
import org.apache.pdfbox.Loader

/**
 * Sjekker at pdfbox kan lese PDF-en, så en ødelagt fil avvises mens brukeren fortsatt er der, og ikke først i journalføringen.
 * `Either.catch` er grensen mot pdfbox, som kaster på alt fra avkortede filer til ødelagte kryssreferansetabeller.
 */
fun erLesbarPdf(dokument: ByteArray): Boolean =
    Either.catch { Loader.loadPDF(dokument).close() }.isRight()
