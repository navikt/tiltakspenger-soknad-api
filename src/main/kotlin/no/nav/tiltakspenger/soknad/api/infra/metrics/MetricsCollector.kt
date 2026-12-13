package no.nav.tiltakspenger.soknad.api.infra.metrics

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

/**
 * Appens egne forretningsmålinger: seks tellere, tidsbruken på søknadsmottaket og alderen på eldste ujournalførte søknad.
 *
 * Navnene her er skrevet med punktum, slik Micrometer vil ha dem, og oversettes til understrek i eksposisjonen.
 * Tellerne får i tillegg `_total`, og [søknadsmottakLatency] får `_seconds` med `_count`, `_sum` og `_max`.
 * Tre av tellerne og målingen for eldste ujournalførte søknad er kontrakter mot varselreglene i `.nais/alerts.yml`, så eksposisjonsnavnene pinnes av `MetricRoutesTest`.
 *
 * @param meterRegistry Registeret målingene registreres i, og som `/metrics` skraper.
 * Injiseres fra [no.nav.tiltakspenger.soknad.api.infra.ApplicationContext] slik at appen har nøyaktig ett register.
 */
class MetricsCollector(
    private val meterRegistry: MeterRegistry,
    private val clock: Clock,
) {
    private data class Måling(val verdi: Double, val utløper: Instant)

    private val alderPåEldsteUjournalførteSøknadSekunder = AtomicReference<Måling?>(null)

    init {
        Gauge
            .builder("tpts.tiltakspenger.soknad.eldste.ujournalforte.alder.sekunder", alderPåEldsteUjournalførteSøknadSekunder) { måling ->
                måling.get()
                    ?.takeUnless { clock.instant().isAfter(it.utløper) }
                    ?.verdi
                    ?: 0.0
            }
            .description("Alder i sekunder på eldste ujournalførte søknad med saksnummer")
            .strongReference(true)
            .register(meterRegistry)
    }

    fun oppdaterAlderPåEldsteUjournalførteSøknadSekunder(sekunder: Double) {
        alderPåEldsteUjournalførteSøknadSekunder.set(
            Måling(
                verdi = sekunder.coerceAtLeast(0.0),
                utløper = clock.instant().plus(Duration.ofMinutes(3)),
            ),
        )
    }

    val antallSøknaderMottattCounter: Counter = Counter
        .builder("tpts.tiltakspenger.soknad.antall.soknader.mottatt")
        .description("Antall søknader mottatt")
        .register(meterRegistry)

    val antallUgyldigeSøknaderCounter: Counter = Counter
        .builder("tpts.tiltakspenger.soknad.antall.ugyldige.soknader")
        .description("Antall ugyldige søknader forsøkt sendt inn")
        .register(meterRegistry)

    val antallFeiledeInnsendingerCounter: Counter = Counter
        .builder("tpts.tiltakspenger.soknad.antall.soknader.feilet")
        .description("Antall feilede søknadsinnsendinger")
        .register(meterRegistry)

    val antallSøknaderUtenEndringerCounter: Counter = Counter
        .builder("tpts.tiltakspenger.soknad.antall.soknader.uten.endringer")
        .description("Antall søknader avvist fordi de har samme tiltaksdeltakelse, periode og svar som en søknad vi allerede har mottatt")
        .register(meterRegistry)

    val antallFeilVedHentPersonaliaCounter: Counter = Counter
        .builder("tpts.tiltakspenger.soknad.antall.feil.ved.hent.personalia")
        .description("Antall ganger personalia-kall har feilet")
        .register(meterRegistry)

    val antallFeilVedHentTiltakCounter: Counter = Counter
        .builder("tpts.tiltakspenger.soknad.antall.feil.ved.hent.tiltak")
        .description("Antall ganger tiltak-kall har feilet")
        .register(meterRegistry)

    val søknadsmottakLatency: Timer = Timer
        .builder("tpts.tiltakspenger.soknad.soknadsmottak.latency")
        .description("Hvor lang tid det tar å prosessere en søknad (i sekunder)")
        .register(meterRegistry)

    /**
     * Starter en måling av søknadsmottaket.
     * Hver utgang av ruta stopper prøven mot [søknadsmottakLatency], slik at varigheten registreres uansett hvilket svar brukeren får.
     */
    fun startSøknadsmottak(): Timer.Sample = Timer.start(meterRegistry)
}
