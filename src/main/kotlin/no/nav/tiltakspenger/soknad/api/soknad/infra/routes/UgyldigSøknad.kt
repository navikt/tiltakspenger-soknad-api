package no.nav.tiltakspenger.soknad.api.soknad.infra.routes

import arrow.core.Nel
import no.nav.tiltakspenger.libs.common.personopplysning.Personopplysning
import tools.jackson.core.JacksonException

/**
 * Grunner til at vi avviser en innsendt søknad som brukerfeil.
 * Ruta mapper variantene til HTTP-status og utgående tekst.
 */
sealed interface UgyldigSøknad {
    data object IkkeMultipart : UgyldigSøknad

    data object ManglerSøknad : UgyldigSøknad

    data object UkjentSkjemafelt : UgyldigSøknad

    /**
     * Feil ved parsing av innsendt søknads-JSON.
     * Maskerer [årsak] i `toString()` fordi Jackson-feilmeldingen kan sitere personopplysninger fra den rå JSON-en og bare hører hjemme i sikkerlogg.
     */
    data class KunneIkkeLeseSøknad(val årsak: JacksonException) :
        UgyldigSøknad,
        Personopplysning {
        override fun begrunnelse(): String =
            "Feilmeldingen fra JSON-parsing kan inneholde utdrag med personopplysninger fra innsendt søknad."

        override fun toString(): String = "KunneIkkeLeseSøknad(årsak=*****)"
    }

    /** Valideringsmeldingene er faste tekster fra [no.nav.tiltakspenger.soknad.api.soknad.valider]. */
    data class ValideringFeilet(val feilmeldinger: Nel<String>) : UgyldigSøknad

    data object VedleggstypeIkkeStøttet : UgyldigSøknad

    data object ForStorForespørsel : UgyldigSøknad
}
