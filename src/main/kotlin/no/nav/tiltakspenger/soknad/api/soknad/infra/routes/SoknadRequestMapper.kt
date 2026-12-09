package no.nav.tiltakspenger.soknad.api.soknad.infra.routes

import arrow.core.Either
import arrow.core.left
import arrow.core.raise.Raise
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import arrow.core.right
import arrow.core.toNonEmptyListOrNull
import io.ktor.http.content.MultiPartData
import io.ktor.http.content.PartData
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.utils.io.toByteArray
import no.nav.tiltakspenger.libs.json.deserialize
import no.nav.tiltakspenger.soknad.api.soknad.SpørsmålsbesvarelserDTO
import no.nav.tiltakspenger.soknad.api.soknad.valider
import no.nav.tiltakspenger.soknad.api.util.godkjentFiltype
import no.nav.tiltakspenger.soknad.api.vedlegg.Vedlegg
import tools.jackson.core.JacksonException
import java.time.Clock

suspend fun taInnSøknadSomMultipart(
    søknadSomMultipart: MultiPartData,
    clock: Clock,
): Either<UgyldigSøknad, Pair<SpørsmålsbesvarelserDTO, List<Vedlegg>>> = either {
    val (spørsmålsbesvarelser, vedlegg) = Either.catchOrThrow<PayloadTooLargeException, Pair<SpørsmålsbesvarelserDTO?, List<Vedlegg>>> {
        lesDeler(søknadSomMultipart, clock)
    }.mapLeft { UgyldigSøknad.ForStorForespørsel }.bind()

    val søknad = ensureNotNull(spørsmålsbesvarelser) { UgyldigSøknad.ManglerSøknad }
    Pair(søknad, vedlegg)
}

private tailrec suspend fun Raise<UgyldigSøknad>.lesDeler(
    søknadSomMultipart: MultiPartData,
    clock: Clock,
    søknad: SpørsmålsbesvarelserDTO? = null,
    vedlegg: List<Vedlegg> = emptyList(),
): Pair<SpørsmålsbesvarelserDTO?, List<Vedlegg>> {
    val part = søknadSomMultipart.readPart() ?: return søknad to vedlegg
    // Parten frigjøres også når en Left avbryter lesingen.
    val (nesteSøknad, nesteVedlegg) = try {
        when (part) {
            is PartData.FormItem -> part.toSpørsmålsbesvarelser(clock).bind() to vedlegg
            is PartData.FileItem -> søknad to (vedlegg + part.toVedlegg().bind())
            else -> søknad to vedlegg
        }
    } finally {
        part.release()
    }
    return lesDeler(søknadSomMultipart, clock, nesteSøknad, nesteVedlegg)
}

/**
 * Leser vedlegget med den suspenderende [PartData.FileItem.provider], ikke den utgåtte `streamProvider`.
 * Den siste gir en blokkerende `InputStream` som venter på bytes fra Nettys event loop — og siden det er den samme tråden som skal levere dem, står kallet i vranglås til klienten gir opp.
 */
suspend fun PartData.FileItem.toVedlegg(): Either<UgyldigSøknad, Vedlegg> {
    val filnavn = this.originalFileName ?: "untitled-${this.hashCode()}"
    val fileBytes = this.provider().toByteArray()
    val contentType = fileBytes.godkjentFiltype() ?: return UgyldigSøknad.VedleggstypeIkkeStøttet.left()
    return Vedlegg(filnavn = filnavn, contentType = contentType, dokument = fileBytes).right()
}

/**
 * JSON som ikke lar seg lese som en søknad, f.eks. et barn uten svar på oppholdssted, er en ugyldig forespørsel og skal gi 400.
 */
fun PartData.FormItem.toSpørsmålsbesvarelser(clock: Clock): Either<UgyldigSøknad, SpørsmålsbesvarelserDTO> = either {
    ensure(name == "søknad") { UgyldigSøknad.UkjentSkjemafelt }
    val søknad = Either.catchOrThrow<JacksonException, SpørsmålsbesvarelserDTO> {
        deserialize<SpørsmålsbesvarelserDTO>(value)
    }.mapLeft { UgyldigSøknad.KunneIkkeLeseSøknad(it) }.bind()
    valider(søknad, clock).toNonEmptyListOrNull()?.let { raise(UgyldigSøknad.ValideringFeilet(it)) }
    søknad
}
