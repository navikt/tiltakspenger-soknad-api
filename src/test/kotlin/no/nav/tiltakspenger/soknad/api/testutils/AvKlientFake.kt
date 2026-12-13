package no.nav.tiltakspenger.soknad.api.testutils

import arrow.atomic.Atomic
import arrow.atomic.update
import arrow.core.Either
import arrow.core.Nel
import arrow.core.right
import no.nav.tiltakspenger.libs.httpklient.HttpKlientError
import no.nav.tiltakspenger.soknad.api.vedlegg.Vedlegg
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.AvKlient
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.http.AvSjekkResultat
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.http.Status

/**
 * Fake for [AvKlient], som melder alle vedlegg rene.
 * Sett [standardStatus] for å øve på det motsatte.
 */
class AvKlientFake(
    private val standardStatus: Status = Status.OK,
) : AvKlient {
    private val skannede = Atomic(emptyList<String>())
    val skannedeFilnavn: List<String> get() = skannede.get()

    override suspend fun scan(vedleggsListe: Nel<Vedlegg>): Either<HttpKlientError, List<AvSjekkResultat>> {
        skannede.update { skannet -> skannet + vedleggsListe.map { it.filnavn } }
        return vedleggsListe.indices.map { index ->
            AvSjekkResultat(filnavn = index.toString(), resultat = standardStatus)
        }.right()
    }
}
