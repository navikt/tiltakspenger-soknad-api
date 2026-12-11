package no.nav.tiltakspenger.soknad.api.vedlegg

/**
 * Hvorfor vedleggene i en søknad ble avvist.
 * Variantene bærer bare strukturerte tall, aldri filnavn eller utgående tekst.
 */
sealed interface VedleggValideringsfeil {
    data class ForMangeVedlegg(val antall: Int) : VedleggValideringsfeil

    data class ForStortVedlegg(val antall: Int) : VedleggValideringsfeil

    data class ForStorSamletStørrelse(val samletStørrelse: Long) : VedleggValideringsfeil

    data object PdfKunneIkkeLeses : VedleggValideringsfeil

    data object BildeKunneIkkeLeses : VedleggValideringsfeil

    data object ForStortBilde : VedleggValideringsfeil
}
