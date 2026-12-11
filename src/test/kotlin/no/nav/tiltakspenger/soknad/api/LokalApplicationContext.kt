package no.nav.tiltakspenger.soknad.api

import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import no.nav.tiltakspenger.libs.texas.client.TexasClient
import no.nav.tiltakspenger.libs.texas.client.TexasClientFake
import no.nav.tiltakspenger.libs.tiltaksdeltakelse.infra.http.pdl.PdlIdentklient
import no.nav.tiltakspenger.libs.tiltaksdeltakelse.infra.http.tiltakshistorikk.TiltakshistorikkKlient
import no.nav.tiltakspenger.soknad.api.antivirus.infra.AvKlient
import no.nav.tiltakspenger.soknad.api.dokarkiv.infra.JournalpostKlient
import no.nav.tiltakspenger.soknad.api.infra.ApplicationContext
import no.nav.tiltakspenger.soknad.api.pdf.PdfGenerator
import no.nav.tiltakspenger.soknad.api.pdl.client.infra.PersonKlient
import no.nav.tiltakspenger.soknad.api.saksbehandlingApi.infra.SaksbehandlingKlient
import no.nav.tiltakspenger.soknad.api.soknad.SøknadRepo
import no.nav.tiltakspenger.soknad.api.testutils.AvKlientFake
import no.nav.tiltakspenger.soknad.api.testutils.JournalpostKlientFake
import no.nav.tiltakspenger.soknad.api.testutils.PdfGeneratorFake
import no.nav.tiltakspenger.soknad.api.testutils.PersonKlientFake
import no.nav.tiltakspenger.soknad.api.testutils.SaksbehandlingKlientFake
import no.nav.tiltakspenger.soknad.api.testutils.StåendeJsonTransport
import no.nav.tiltakspenger.soknad.api.testutils.kometDeltakelse
import no.nav.tiltakspenger.soknad.api.testutils.nyttTestFødselsnummer
import no.nav.tiltakspenger.soknad.api.testutils.pdlIdenterRespons
import no.nav.tiltakspenger.soknad.api.testutils.tiltakshistorikkRespons
import no.nav.tiltakspenger.soknad.api.util.getGyldigTexasIntrospectionResponse
import java.time.Clock
import java.time.LocalDate

/**
 * Konteksten [LokalMain] kjører med.
 * Ingen av de utgående avhengighetene rører nettverket, og Texas godtar hvilket som helst token, så postgres er det eneste som må kjøre ved siden av.
 *
 * De fleste avhengighetene er byttet ut med sin egen fake.
 * Tiltaksdeltakelsene er unntaket: der står de ekte klientene med et stående svar i stedet for nettverk, siden hentingen går om to kilder og det er kjeden mellom dem som er verdt å kjøre lokalt.
 *
 * Klientene selv dekkes av sine egne tester over `FakeHttpTransport`; her er poenget at appen kjører uten eksterne avhengigheter.
 *
 * Konteksten gjør ingen I/O ved konstruksjon — [søknadRepo] tas inn ferdig, akkurat som i [ApplicationContext] — slik at den kan bygges i en test.
 */
class LokalApplicationContext(
    clock: Clock,
    søknadRepo: SøknadRepo,
    private val fnr: String = nyttTestFødselsnummer(),
    /** Eget register per kontekst, slik at to kontekster i samme JVM ikke kolliderer på det samme prosessnavnet. */
    meterRegistry: PrometheusMeterRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT),
) : ApplicationContext(
    clock = clock,
    søknadRepo = søknadRepo,
    meterRegistry = meterRegistry,
) {
    /** Barn under 16 år, slik at barnetillegg kan fylles ut lokalt. */
    private val barn: Map<String, LocalDate> = mapOf(
        nyttTestFødselsnummer() to LocalDate.now(clock).minusYears(8),
        nyttTestFødselsnummer() to LocalDate.now(clock).minusYears(12),
    )

    override val texasClient: TexasClient = TexasClientFake(
        clock = clock,
        ukjentToken = { _, _ -> getGyldigTexasIntrospectionResponse(fnr = fnr, acr = "idporten-loa-high") },
    )

    override val personKlient: PersonKlient = PersonKlientFake(clock = clock, standardBarn = barn)

    /**
     * Tiltaksdeltakelsene lokalt: de ekte klientene med et stående svar i stedet for nettverk, så hele hentingen kjører — auth, deserialisering, søknadsguarden og tidsromsfilteret.
     *
     * Deltakelsen har både fra- og til-dato med vilje.
     * Søknaden lar deg ikke velge et tiltak som mangler en av dem, men viser det i stedet under «tiltak som mangler start- eller sluttdato», og der stopper utfyllingen.
     */
    override val pdlIdentklient: PdlIdentklient = PdlIdentklient(
        baseUrl = "http://lokal-pdl",
        clock = clock,
        authTokenProvider = systemTokenProvider(Configuration.pdlScope),
        transport = StåendeJsonTransport { pdlIdenterRespons(fnr) },
    )

    override val tiltakshistorikkKlient: TiltakshistorikkKlient = TiltakshistorikkKlient(
        baseUrl = "http://lokal-tiltakshistorikk",
        clock = clock,
        authTokenProvider = systemTokenProvider(Configuration.tiltakshistorikkScope),
        transport = StåendeJsonTransport {
            tiltakshistorikkRespons(
                kometDeltakelse(
                    fnr = fnr,
                    tittel = "Arbeidsforberedende trening hos Lokal arrangør AS",
                    arrangørnavn = "Lokal arrangør AS",
                    fraOgMed = LocalDate.now(clock).minusMonths(1),
                    tilOgMed = LocalDate.now(clock).plusMonths(3),
                ),
            )
        },
    )

    override val avKlient: AvKlient = AvKlientFake()

    override val pdfGenerator: PdfGenerator = PdfGeneratorFake()

    override val journalpostKlient: JournalpostKlient = JournalpostKlientFake()

    override val saksbehandlingKlient: SaksbehandlingKlient = SaksbehandlingKlientFake()
}
