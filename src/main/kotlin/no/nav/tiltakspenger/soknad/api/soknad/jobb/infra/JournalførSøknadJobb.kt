package no.nav.tiltakspenger.soknad.api.soknad.jobb.infra

import arrow.core.Either
import arrow.core.getOrElse
import io.github.oshai.kotlinlogging.KotlinLogging
import no.nav.tiltakspenger.libs.common.CorrelationId
import no.nav.tiltakspenger.libs.common.SøknadId
import no.nav.tiltakspenger.libs.common.nå
import no.nav.tiltakspenger.libs.jobber.TaskResultat
import no.nav.tiltakspenger.libs.jobber.tilSamletResultat
import no.nav.tiltakspenger.soknad.api.metrics.MetricsCollector
import no.nav.tiltakspenger.soknad.api.pdl.infra.PdlService
import no.nav.tiltakspenger.soknad.api.soknad.SøknadRepo
import no.nav.tiltakspenger.soknad.api.soknad.jobb.journalforing.infra.JournalforingService
import java.time.Clock

/**
 * Journalfører søknader fra køen, som bare henter søknads-id-er.
 * En feil stopper bare den ene søknaden, som prøves igjen neste kjøring.
 */
class JournalførSøknadJobb(
    private val søknadRepo: SøknadRepo,
    private val pdlService: PdlService,
    private val journalforingService: JournalforingService,
    private val clock: Clock,
    private val metricsCollector: MetricsCollector,
) {
    private val log = KotlinLogging.logger {}

    suspend fun kjør(correlationId: CorrelationId): TaskResultat {
        val resultat = søknadRepo.hentIderTilJournalføring()
            .map { søknadId -> journalfør(søknadId, correlationId) }
            .tilSamletResultat()

        Either.catch {
            metricsCollector.oppdaterAlderPåEldsteUjournalførteSøknadSekunder(
                søknadRepo.alderPåEldsteUjournalførteSøknadSekunder(nå(clock)),
            )
        }.onLeft {
            log.warn(it) { "Kunne ikke oppdatere metrikk for eldste ujournalførte søknad." }
        }

        return resultat
    }

    suspend fun journalfør(søknadId: SøknadId, correlationId: CorrelationId): TaskResultat = Either.catch {
        val søknad = søknadRepo.hentTilJournalføring(søknadId) ?: return TaskResultat.IngenArbeid
        log.info { "JournalførSøknadJobb: Prøver å journalføre søknad $søknadId med saksnummer ${søknad.saksnummer}" }
        val navn = pdlService.hentNavnForFnr(søknad.fnr, correlationId).getOrElse { return TaskResultat.Feilet }
        val (journalpostId, søknadDto) = journalforingService.opprettDokumenterOgArkiverIDokarkiv(
            spørsmålsbesvarelser = søknad.spørsmålsbesvarelser,
            fnr = søknad.fnr.verdi,
            fornavn = navn.fornavn,
            etternavn = navn.etternavn,
            vedlegg = søknad.vedlegg,
            acr = søknad.acr,
            innsendingTidspunkt = søknad.opprettet,
            søknadId = søknad.id,
            saksnummer = søknad.saksnummer,
            callId = correlationId.toString(),
        ).getOrElse { return TaskResultat.Feilet }
        søknadRepo.markerJournalført(
            søknadId = søknadId,
            journalpostId = journalpostId,
            journalført = nå(clock),
            fornavn = navn.fornavn,
            etternavn = navn.etternavn,
            søknad = søknadDto,
        )
        log.info { "JournalførSøknadJobb: Vi har journalført søknad $søknadId med saksnummer ${søknad.saksnummer}" }
        TaskResultat.Ferdig
    }.getOrElse {
        log.error(it) { "JournalførSøknadJobb: Uventet feil for søknad $søknadId. Prøves igjen neste kjøring." }
        TaskResultat.Feilet
    }
}
