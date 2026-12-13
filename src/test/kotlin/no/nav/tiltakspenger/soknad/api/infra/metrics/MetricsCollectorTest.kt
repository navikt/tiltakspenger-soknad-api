package no.nav.tiltakspenger.soknad.api.infra.metrics

import io.kotest.matchers.shouldBe
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import no.nav.tiltakspenger.libs.common.fixedClock
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicReference

class MetricsCollectorTest {
    @Test
    fun `registrerer tellere og timer som kan brukes`() {
        val meterRegistry = SimpleMeterRegistry()
        val metricsCollector = MetricsCollector(meterRegistry, fixedClock)

        metricsCollector.antallSøknaderMottattCounter.increment()
        metricsCollector.antallUgyldigeSøknaderCounter.increment()
        metricsCollector.antallFeiledeInnsendingerCounter.increment()
        metricsCollector.antallFeilVedHentPersonaliaCounter.increment()
        metricsCollector.antallFeilVedHentTiltakCounter.increment()
        metricsCollector.startSøknadsmottak().stop(metricsCollector.søknadsmottakLatency)

        metricsCollector.antallSøknaderMottattCounter.count() shouldBe 1.0
        metricsCollector.søknadsmottakLatency.count() shouldBe 1L
    }

    @Test
    fun `eldste ujournalførte søknad starter på null og oppdateres uten negative verdier`() {
        val meterRegistry = SimpleMeterRegistry()
        val metricsCollector = MetricsCollector(meterRegistry, fixedClock)
        val gauge = meterRegistry.find("tpts.tiltakspenger.soknad.eldste.ujournalforte.alder.sekunder").gauge()!!

        gauge.value() shouldBe 0.0
        metricsCollector.oppdaterAlderPåEldsteUjournalførteSøknadSekunder(42.0)
        gauge.value() shouldBe 42.0
        metricsCollector.oppdaterAlderPåEldsteUjournalførteSøknadSekunder(-1.0)
        gauge.value() shouldBe 0.0
    }

    @Test
    fun `eldste ujournalførte søknad utløper etter tre minutter`() {
        val nå = AtomicReference(Instant.parse("2026-01-01T00:00:00Z"))
        val clock = MutableClock(nå)
        val meterRegistry = SimpleMeterRegistry()
        val metricsCollector = MetricsCollector(meterRegistry, clock)
        val gauge = meterRegistry.find("tpts.tiltakspenger.soknad.eldste.ujournalforte.alder.sekunder").gauge()!!

        metricsCollector.oppdaterAlderPåEldsteUjournalførteSøknadSekunder(42.0)
        nå.set(nå.get().plus(Duration.ofMinutes(3)))
        gauge.value() shouldBe 42.0
        nå.set(nå.get().plusNanos(1))
        gauge.value() shouldBe 0.0
    }

    private class MutableClock(
        private val nå: AtomicReference<Instant>,
        private val zone: ZoneId = ZoneOffset.UTC,
    ) : Clock() {
        override fun getZone(): ZoneId = zone

        override fun withZone(zone: ZoneId): Clock = MutableClock(nå, zone)

        override fun instant(): Instant = nå.get()
    }
}
