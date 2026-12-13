package no.nav.tiltakspenger.soknad.api.identhendelse

import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.matchers.shouldBe
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.test.runTest
import no.nav.tiltakspenger.libs.common.fixedClock
import no.nav.tiltakspenger.libs.common.personopplysning.Fnr
import no.nav.tiltakspenger.libs.common.random
import no.nav.tiltakspenger.libs.json.serialize
import no.nav.tiltakspenger.libs.kafka.infra.KafkaConfig
import no.nav.tiltakspenger.soknad.api.identhendelse.infra.IdenthendelseService
import no.nav.tiltakspenger.soknad.api.identhendelse.infra.kafka.IdenthendelseConsumer
import no.nav.tiltakspenger.soknad.api.identhendelse.infra.kafka.IdenthendelseDto
import no.nav.tiltakspenger.soknad.api.testutils.FakeSøknadRepo
import no.nav.tiltakspenger.soknad.api.util.genererMottattSøknadForTest
import org.junit.jupiter.api.Test
import java.util.UUID

/** Ende-til-ende for identhendelser: fra Kafka-meldingen, gjennom servicen og ned i repoet. */
class IdenthendelseConsumerTest {
    private val søknadRepo = FakeSøknadRepo()

    private fun consumer(topic: String) = IdenthendelseConsumer(
        identhendelseService = IdenthendelseService(søknadRepo),
        topic = topic,
        kafkaConfig = KafkaConfig(kafkaBrokers = "localhost:9092"),
        clock = fixedClock,
        meterRegistry = SimpleMeterRegistry(),
    )

    @Test
    fun `consume oppdaterer fødselsnummeret på brukerens søknader, og lar andre være i fred`() = runTest {
        val gammeltFnr = Fnr.random()
        val nyttFnr = Fnr.random()
        val urelatertFnr = Fnr.random()
        val søknad = genererMottattSøknadForTest(fnr = gammeltFnr.verdi)
        val annenBrukersSøknad = genererMottattSøknadForTest(fnr = urelatertFnr.verdi)
        søknadRepo.lagre(søknad)
        søknadRepo.lagre(annenBrukersSøknad)
        val identhendelse = IdenthendelseDto(gammeltFnr = gammeltFnr.verdi, nyttFnr = nyttFnr.verdi)

        consumer("identhendelse-oppdater").consume(UUID.randomUUID(), serialize(identhendelse))

        søknadRepo.hentSøknad(søknad.id)?.fnr shouldBe nyttFnr.verdi
        søknadRepo.hentSøknad(annenBrukersSøknad.id)?.fnr shouldBe urelatertFnr.verdi
    }

    @Test
    fun `run starter og stop stopper consumeren uten kjørende broker`() {
        val consumer = consumer("identhendelse-run-stop")

        val job = consumer.run()
        consumer.stop()

        job.isCompleted shouldBe true
    }

    @Test
    fun `default kafka-config utenfor Nais konstrueres uten miljølesing`() {
        // Utelatt kafkaConfig-parameter evaluerer defaulten (lokal KafkaConfig utenfor Nais) ved konstruksjon.
        shouldNotThrowAny {
            IdenthendelseConsumer(
                identhendelseService = IdenthendelseService(søknadRepo),
                topic = "identhendelse-default-config",
                clock = fixedClock,
                meterRegistry = SimpleMeterRegistry(),
            )
        }
    }
}
