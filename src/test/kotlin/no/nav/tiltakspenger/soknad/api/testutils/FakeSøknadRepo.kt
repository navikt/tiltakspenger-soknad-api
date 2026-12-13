package no.nav.tiltakspenger.soknad.api.testutils

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import no.nav.tiltakspenger.libs.common.JournalpostId
import no.nav.tiltakspenger.libs.common.SøknadId
import no.nav.tiltakspenger.libs.common.personopplysning.Fnr
import no.nav.tiltakspenger.soknad.api.søknad.Behandlingsutfall
import no.nav.tiltakspenger.soknad.api.søknad.MottattSøknad
import no.nav.tiltakspenger.soknad.api.søknad.Søknad
import no.nav.tiltakspenger.soknad.api.søknad.SøknadFinnesIkke
import no.nav.tiltakspenger.soknad.api.søknad.SøknadRepo
import no.nav.tiltakspenger.soknad.api.søknad.TidligereSøknad
import no.nav.tiltakspenger.soknad.api.søknad.duplikatAv
import no.nav.tiltakspenger.soknad.api.søknad.jobb.SøknadTilJournalføring
import no.nav.tiltakspenger.soknad.api.søknad.jobb.SøknadTilSaksbehandling
import no.nav.tiltakspenger.soknad.api.søknad.jobb.SøknadUtenSaksnummer
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory [SøknadRepo] for e2e-tester som ikke tester noe databasespesifikt.
 * Filtreringen speiler where-klausulene i [no.nav.tiltakspenger.soknad.api.søknad.infra.repo.SøknadPostgresRepo], som har sin egen test mot ekte Postgres.
 */
class FakeSøknadRepo : SøknadRepo {
    private val søknader = ConcurrentHashMap<SøknadId, MottattSøknad>()
    private val behandlingsutfall = ConcurrentHashMap<SøknadId, Behandlingsutfall>()

    private val arenasøknader = ConcurrentHashMap.newKeySet<SøknadId>()

    /** Settes av tester som skal øve feilstien når lagring feiler. */
    var kastVedLagring: Throwable? = null

    /** Settes av tester som skal øve feilstien når en av jobbenes oppdateringer feiler. */
    var kastVedOppdatering: Throwable? = null

    /** Settes av tester som skal øve feilstien når alder på eldste ujournalførte søknad ikke kan hentes. */
    var kastVedHentingAvAlderPåEldsteUjournalførteSøknad: Throwable? = null

    val alle: List<MottattSøknad> get() = søknader.values.toList()

    override fun lagre(mottattSøknad: MottattSøknad) {
        kastVedLagring?.let { throw it }
        søknader[mottattSøknad.id] = mottattSøknad
    }

    @Synchronized
    override fun lagreHvisIkkeDuplikat(mottattSøknad: MottattSøknad): Either<TidligereSøknad, Unit> {
        hentTidligereSøknader(mottattSøknad.fnr).duplikatAv(mottattSøknad.søknadSpm)?.let { return it.left() }
        return lagre(mottattSøknad).right()
    }

    override fun hentTidligereSøknader(fnr: String, limit: Int): List<TidligereSøknad> =
        alle.filter { it.fnr == fnr }.sortedByDescending { it.opprettet }.take(limit).map {
            TidligereSøknad(id = it.id, mottatt = it.opprettet, svar = it.søknadSpm, behandlingsutfall = behandlingsutfall[it.id])
        }

    fun hentBehandlingsutfall(søknadId: SøknadId): Behandlingsutfall? = behandlingsutfall[søknadId]

    @Synchronized
    override fun lagreBehandlingsutfall(søknadId: SøknadId, behandlingsutfall: Behandlingsutfall): Either<SøknadFinnesIkke, Unit> {
        if (!søknader.containsKey(søknadId)) return SøknadFinnesIkke.left()
        this.behandlingsutfall.merge(søknadId, behandlingsutfall) { lagret, nytt ->
            if (nytt.tidspunkt >= lagret.tidspunkt) nytt else lagret
        }
        return Unit.right()
    }

    /** Søknaden slik den ligger i faken, for tester som vil se hva jobbene skrev. */
    fun hentSøknad(søknadId: SøknadId): MottattSøknad? = søknader[søknadId]

    /** Lagrer søknaden som en gammel arena-søknad, en dataform som bare finnes i historiske rader. */
    fun lagreSomArenasøknad(mottattSøknad: MottattSøknad) {
        lagre(mottattSøknad)
        arenasøknader.add(mottattSøknad.id)
    }

    private fun MottattSøknad.erArenasøknad(): Boolean = id in arenasøknader

    private fun MottattSøknad.manglerSaksnummer(): Boolean = saksnummer == null && !erArenasøknad()

    private fun MottattSøknad.skalJournalføres(): Boolean = journalført == null && saksnummer != null

    private fun MottattSøknad.skalTilSaksbehandling(): Boolean = journalført != null && sendtTilVedtak == null && !erArenasøknad()

    private fun List<MottattSøknad>.køen(limit: Int): List<SøknadId> = sortedBy { it.opprettet }.take(limit).map { it.id }

    /** Oppdaterer søknaden hvis den finnes og [skalOppdateres] holder, slik where-klausulen gjør i Postgres. */
    @Synchronized
    private fun oppdater(søknadId: SøknadId, skalOppdateres: (MottattSøknad) -> Boolean, endring: (MottattSøknad) -> MottattSøknad) {
        kastVedOppdatering?.let { throw it }
        søknader.computeIfPresent(søknadId) { _, søknad -> if (skalOppdateres(søknad)) endring(søknad) else søknad }
    }

    override fun hentIderUtenSaksnummer(limit: Int): List<SøknadId> = alle.filter { it.manglerSaksnummer() }.køen(limit)

    override fun hentUtenSaksnummer(søknadId: SøknadId): SøknadUtenSaksnummer? =
        søknader[søknadId]?.takeIf { it.manglerSaksnummer() }?.let { SøknadUtenSaksnummer(id = it.id, fnr = Fnr.fromString(it.fnr)) }

    override fun lagreSaksnummer(søknadId: SøknadId, saksnummer: String) =
        oppdater(søknadId, { it.saksnummer == null }) { it.copy(saksnummer = saksnummer) }

    override fun hentIderTilJournalføring(limit: Int): List<SøknadId> = alle.filter { it.skalJournalføres() }.køen(limit)

    override fun hentTilJournalføring(søknadId: SøknadId): SøknadTilJournalføring? =
        søknader[søknadId]?.takeIf { it.skalJournalføres() }?.let {
            SøknadTilJournalføring(
                id = it.id,
                fnr = Fnr.fromString(it.fnr),
                acr = it.acr,
                opprettet = it.opprettet,
                spørsmålsbesvarelser = it.søknadSpm,
                vedlegg = it.vedlegg,
                saksnummer = checkNotNull(it.saksnummer),
            )
        }

    override fun alderPåEldsteUjournalførteSøknadSekunder(nå: LocalDateTime): Double {
        kastVedHentingAvAlderPåEldsteUjournalførteSøknad?.let { throw it }
        return alle.filter { it.skalJournalføres() }
            .minOfOrNull { it.opprettet }
            ?.let { Duration.between(it, nå).toNanos() / 1_000_000_000.0 }
            ?: 0.0
    }

    override fun markerJournalført(
        søknadId: SøknadId,
        journalpostId: JournalpostId,
        journalført: LocalDateTime,
        fornavn: String,
        etternavn: String,
        søknad: Søknad,
    ) = oppdater(søknadId, { it.journalført == null && it.saksnummer != null }) {
        it.copy(journalpostId = journalpostId, journalført = journalført, fornavn = fornavn, etternavn = etternavn, søknad = søknad)
    }

    override fun hentIderTilSaksbehandling(limit: Int): List<SøknadId> = alle.filter { it.skalTilSaksbehandling() }.køen(limit)

    override fun hentTilSaksbehandling(søknadId: SøknadId): SøknadTilSaksbehandling? =
        søknader[søknadId]?.takeIf { it.skalTilSaksbehandling() }?.let {
            SøknadTilSaksbehandling(
                id = it.id,
                søknad = checkNotNull(it.søknad),
                journalpostId = checkNotNull(it.journalpostId),
                saksnummer = checkNotNull(it.saksnummer),
            )
        }

    override fun markerSendtTilSaksbehandling(søknadId: SøknadId, sendt: LocalDateTime) =
        oppdater(søknadId, { it.sendtTilVedtak == null }) { it.copy(sendtTilVedtak = sendt) }

    override fun oppdaterFnr(gammeltFnr: Fnr, nyttFnr: Fnr) {
        alle.filter { it.fnr == gammeltFnr.verdi }.forEach { søknad ->
            søknader[søknad.id] = søknad.copy(fnr = nyttFnr.verdi)
        }
    }
}
