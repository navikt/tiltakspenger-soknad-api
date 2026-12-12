package no.nav.tiltakspenger.soknad.api.soknad

import arrow.core.Either
import no.nav.tiltakspenger.libs.common.JournalpostId
import no.nav.tiltakspenger.libs.common.SøknadId
import no.nav.tiltakspenger.libs.common.personopplysning.Fnr
import no.nav.tiltakspenger.soknad.api.domain.Søknad
import no.nav.tiltakspenger.soknad.api.soknad.jobb.SøknadTilJournalføring
import no.nav.tiltakspenger.soknad.api.soknad.jobb.SøknadTilSaksbehandling
import no.nav.tiltakspenger.soknad.api.soknad.jobb.SøknadUtenSaksnummer
import java.time.LocalDateTime

/**
 * Lagring av mottatte søknader.
 * Implementasjonen mot Postgres er [SøknadPostgresRepo]; tester bruker en in-memory fake.
 */
interface SøknadRepo {
    fun lagre(mottattSøknad: MottattSøknad)

    /**
     * Lagrer søknaden, med mindre den er en duplikat av en tidligere søknad (se [duplikatAv]).
     * Oppslaget og lagringen skjer i én transaksjon under en lås per fnr, så to samtidige innsendinger ikke begge slipper gjennom.
     *
     * @return den tidligere søknaden som `Left` når søknaden ikke ble lagret.
     */
    fun lagreHvisIkkeDuplikat(mottattSøknad: MottattSøknad): Either<TidligereSøknad, Unit>

    /** De nyeste søknadene brukeren har sendt inn, høyst [limit], med svarene men uten vedlegg. */
    fun hentTidligereSøknader(fnr: String, limit: Int = 100): List<TidligereSøknad>

    /**
     * Lagrer utfallet av behandlingen av søknaden.
     * Et utfall fra et eldre vedtak enn det som allerede er lagret, overskriver ikke.
     */
    fun lagreBehandlingsutfall(søknadId: SøknadId, behandlingsutfall: Behandlingsutfall): Either<SøknadFinnesIkke, Unit>

    /** De eldste tiltakspenger-søknadene som ennå ikke har fått tildelt saksnummer fra saksbehandling-api, høyst [limit]. */
    fun hentIderUtenSaksnummer(limit: Int = 100): List<SøknadId>

    /** Søknaden, hvis den fortsatt mangler saksnummer. */
    fun hentUtenSaksnummer(søknadId: SøknadId): SøknadUtenSaksnummer?

    /** Lagrer saksnummeret, med mindre søknaden allerede har fått et. */
    fun lagreSaksnummer(søknadId: SøknadId, saksnummer: String)

    /** De eldste ujournalførte søknadene med saksnummer, høyst [limit]. */
    fun hentIderTilJournalføring(limit: Int = 100): List<SøknadId>

    /** Søknaden, hvis den fortsatt skal journalføres. */
    fun hentTilJournalføring(søknadId: SøknadId): SøknadTilJournalføring?

    /** Alder i sekunder på den eldste ujournalførte søknaden som har fått saksnummer, eller 0 når køen er tom. */
    fun alderPåEldsteUjournalførteSøknadSekunder(nå: LocalDateTime): Double

    /** Lagrer journalføringen, med mindre søknaden allerede er journalført. */
    fun markerJournalført(
        søknadId: SøknadId,
        journalpostId: JournalpostId,
        journalført: LocalDateTime,
        fornavn: String,
        etternavn: String,
        søknad: Søknad,
    )

    /** De eldste journalførte tiltakspenger-søknadene som ennå ikke er sendt videre til saksbehandling-api, høyst [limit]. */
    fun hentIderTilSaksbehandling(limit: Int = 100): List<SøknadId>

    /** Søknaden, hvis den er journalført og fortsatt skal sendes til saksbehandling-api. */
    fun hentTilSaksbehandling(søknadId: SøknadId): SøknadTilSaksbehandling?

    /** Lagrer når søknaden ble sendt til saksbehandling-api, med mindre det allerede er lagret. */
    fun markerSendtTilSaksbehandling(søknadId: SøknadId, sendt: LocalDateTime)

    fun oppdaterFnr(gammeltFnr: Fnr, nyttFnr: Fnr)
}
