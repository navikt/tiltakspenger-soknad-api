package no.nav.tiltakspenger.soknad.api.infra

import io.github.oshai.kotlinlogging.KLogger
import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import no.nav.tiltakspenger.libs.logging.Sikkerlogg
import no.nav.tiltakspenger.libs.logging.infra.KotlinLoggingSikkerlogg
import no.nav.tiltakspenger.libs.texas.client.TexasClient
import no.nav.tiltakspenger.libs.texas.client.TexasHttpClient
import no.nav.tiltakspenger.libs.texas.client.TexasSystemTokenProvider
import no.nav.tiltakspenger.libs.tiltaksdeltakelse.infra.http.pdl.PdlIdentklient
import no.nav.tiltakspenger.libs.tiltaksdeltakelse.infra.http.tiltakshistorikk.TiltakshistorikkHenter
import no.nav.tiltakspenger.libs.tiltaksdeltakelse.infra.http.tiltakshistorikk.TiltakshistorikkKlient
import no.nav.tiltakspenger.soknad.api.Configuration
import no.nav.tiltakspenger.soknad.api.identhendelse.infra.IdenthendelseService
import no.nav.tiltakspenger.soknad.api.identhendelse.infra.kafka.IdenthendelseConsumer
import no.nav.tiltakspenger.soknad.api.infra.metrics.MetricsCollector
import no.nav.tiltakspenger.soknad.api.journalføring.infra.DokarkivService
import no.nav.tiltakspenger.soknad.api.journalføring.infra.JournalforingService
import no.nav.tiltakspenger.soknad.api.journalføring.infra.JournalpostKlient
import no.nav.tiltakspenger.soknad.api.journalføring.infra.http.DokarkivClient
import no.nav.tiltakspenger.soknad.api.pdf.PdfGenerator
import no.nav.tiltakspenger.soknad.api.pdf.PdfService
import no.nav.tiltakspenger.soknad.api.pdf.PdfServiceImpl
import no.nav.tiltakspenger.soknad.api.pdf.infra.http.PdfClient
import no.nav.tiltakspenger.soknad.api.person.infra.PdlService
import no.nav.tiltakspenger.soknad.api.person.infra.http.PdlClient
import no.nav.tiltakspenger.soknad.api.person.infra.http.PersonKlient
import no.nav.tiltakspenger.soknad.api.saksbehandling.SaksbehandlingKlient
import no.nav.tiltakspenger.soknad.api.saksbehandling.infra.http.SaksbehandlingApiKlient
import no.nav.tiltakspenger.soknad.api.søknad.BehandlingsutfallService
import no.nav.tiltakspenger.soknad.api.søknad.NySøknadService
import no.nav.tiltakspenger.soknad.api.søknad.SøknadRepo
import no.nav.tiltakspenger.soknad.api.søknad.infra.jobb.JournalførSøknadJobb
import no.nav.tiltakspenger.soknad.api.søknad.infra.jobb.KnyttSøknadTilSakJobb
import no.nav.tiltakspenger.soknad.api.søknad.infra.jobb.SendSøknadTilSaksbehandlingJobb
import no.nav.tiltakspenger.soknad.api.tiltak.infra.http.TiltakService
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.AvKlient
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.AvService
import no.nav.tiltakspenger.soknad.api.vedlegg.infra.http.ClamAvClient
import java.time.Clock

/**
 * Wiringen av applikasjonen, etter samme mønster som de øvrige appene i flåten.
 * Alt bygges `by lazy` og er `open`, slik at en test-kontekst kan overstyre enkeltavhengigheter med fakes uten at basen rekker å bygge produksjonsvarianten først.
 *
 * Konteksten leser [Configuration] selv, men gjør ingen I/O ved konstruksjon.
 * Derfor tas datasource-avhengigheten inn ferdig som [søknadRepo] — [no.nav.tiltakspenger.soknad.api.infra.db.DataSourceSetup] kobler til ved konstruksjon, og en kontekst som gjorde det kunne ikke vært bygget i en test.
 * Av samme grunn tas [meterRegistry] inn: registeret konstrueres i komposisjonsroten, slik at målingene havner i det samme registeret som `/metrics` skraper.
 */
open class ApplicationContext(
    open val clock: Clock,
    open val søknadRepo: SøknadRepo,
    /**
     * Registeret Ktor, appens egne tellere, jobbene og Kafka-consumeren fører målingene sine i, og som `/metrics` skraper.
     * Injiseres fra komposisjonsroten slik at appen har nøyaktig ett register.
     * Test- og lokalkontekstene lager sitt eget, siden et prosessnavn bare kan registreres én gang per register.
     */
    val meterRegistry: PrometheusMeterRegistry,
) {
    open val metricsCollector: MetricsCollector by lazy {
        MetricsCollector(
            meterRegistry = meterRegistry,
            clock = clock,
        )
    }

    /**
     * Loggeren til søknadsruta, med samme navn som da ruta lagde den selv.
     * Injiseres slik at testene kan fange loggen og se at den ikke inneholder personopplysninger.
     */
    open val søknadRoutesLogger: KLogger = KotlinLogging.logger("no.nav.tiltakspenger.soknad.api.søknad.infra.routes.SøknadRoutes")

    open val sikkerlogg: Sikkerlogg by lazy {
        KotlinLoggingSikkerlogg(
            appNavn = Configuration.naisAppName,
            gcpProsjektId = Configuration.gcpTeamProjectId,
        )
    }

    open val texasClient: TexasClient by lazy {
        TexasHttpClient(
            introspectionUrl = Configuration.tokenIntrospectionEndpoint,
            tokenUrl = Configuration.tokenEndpoint,
            tokenExchangeUrl = Configuration.tokenExchangeEndpoint,
            clock = clock,
        )
    }

    /**
     * Scope-verdiene våre kommer fra nais-manifestet på formen `prod-fss:pdl:pdl-api`, mens Azure AD krever `api://prod-fss.pdl.pdl-api/.default`.
     * Omskrivingen må derfor stå på (default i [TexasSystemTokenProvider]) — skrur man den av, svarer Azure AD `invalid_scope` (AADSTS1002012) på alle systemtokens.
     * Appene som sender inn ferdige `api://…/.default`-scopes gjør det motsatte valget; her er det den korte formen som gjelder.
     */
    fun systemTokenProvider(scope: String) = TexasSystemTokenProvider(
        texasClient = texasClient,
        audienceTarget = scope,
    )

    open val personKlient: PersonKlient by lazy {
        PdlClient(
            endepunkt = Configuration.pdlUrl,
            clock = clock,
            pdlScope = Configuration.pdlScope,
            texasClient = texasClient,
            authTokenProvider = systemTokenProvider(Configuration.pdlScope),
        )
    }

    /**
     * De tre neste utgjør hentingen av tiltaksdeltakelser: identer fra PDL, historikk fra `tiltakshistorikk` hos Team Valp, og tjenesten som binder dem sammen.
     * Begge klientene går med systemtoken; brukertokenet autentiserer bare inn til oss.
     */
    open val pdlIdentklient: PdlIdentklient by lazy {
        PdlIdentklient(
            baseUrl = Configuration.pdlBaseUrl,
            clock = clock,
            authTokenProvider = systemTokenProvider(Configuration.pdlScope),
        )
    }

    open val tiltakshistorikkKlient: TiltakshistorikkKlient by lazy {
        TiltakshistorikkKlient(
            baseUrl = Configuration.tiltakshistorikkUrl,
            clock = clock,
            authTokenProvider = systemTokenProvider(Configuration.tiltakshistorikkScope),
        )
    }

    open val tiltakshistorikkHenter: TiltakshistorikkHenter by lazy {
        TiltakshistorikkHenter(
            tiltakshistorikkKlient = tiltakshistorikkKlient,
            pdlIdentklient = pdlIdentklient,
            clock = clock,
        )
    }

    open val avKlient: AvKlient by lazy {
        ClamAvClient(
            avEndpoint = Configuration.avUrl,
            clock = clock,
        )
    }

    open val pdfGenerator: PdfGenerator by lazy {
        PdfClient(
            pdfgenrsEndpoint = Configuration.pdfgenrsUrl,
            clock = clock,
        )
    }

    open val journalpostKlient: JournalpostKlient by lazy {
        DokarkivClient(
            baseUrl = Configuration.dokarkivUrl,
            clock = clock,
            authTokenProvider = systemTokenProvider(Configuration.dokarkivScope),
        )
    }

    open val saksbehandlingKlient: SaksbehandlingKlient by lazy {
        SaksbehandlingApiKlient(
            baseUrl = Configuration.saksbehandlingApiUrl,
            clock = clock,
            authTokenProvider = systemTokenProvider(Configuration.saksbehandlingApiScope),
        )
    }

    open val pdfService: PdfService by lazy { PdfServiceImpl(pdfGenerator) }
    open val dokarkivService: DokarkivService by lazy { DokarkivService(journalpostKlient) }
    open val journalforingService: JournalforingService by lazy {
        JournalforingService(
            pdfService = pdfService,
            dokarkivService = dokarkivService,
            sikkerlogg = sikkerlogg,
        )
    }

    open val pdlService: PdlService by lazy { PdlService(personKlient, clock, sikkerlogg) }
    open val tiltakService: TiltakService by lazy { TiltakService(tiltakshistorikkHenter, søknadRepo, clock, sikkerlogg) }
    open val avService: AvService by lazy { AvService(avKlient, sikkerlogg) }
    open val nySøknadService: NySøknadService by lazy { NySøknadService(søknadRepo) }
    open val behandlingsutfallService: BehandlingsutfallService by lazy { BehandlingsutfallService(søknadRepo) }
    open val identhendelseService: IdenthendelseService by lazy { IdenthendelseService(søknadRepo) }
    open val identhendelseConsumer: IdenthendelseConsumer by lazy {
        IdenthendelseConsumer(
            identhendelseService = identhendelseService,
            topic = Configuration.identhendelseTopic,
            clock = clock,
            meterRegistry = meterRegistry,
        )
    }

    open val knyttSøknadTilSakJobb: KnyttSøknadTilSakJobb by lazy {
        KnyttSøknadTilSakJobb(
            søknadRepo = søknadRepo,
            saksbehandlingKlient = saksbehandlingKlient,
            sikkerlogg = sikkerlogg,
        )
    }
    open val journalførSøknadJobb: JournalførSøknadJobb by lazy {
        JournalførSøknadJobb(
            søknadRepo = søknadRepo,
            pdlService = pdlService,
            journalforingService = journalforingService,
            clock = clock,
            metricsCollector = metricsCollector,
        )
    }
    open val sendSøknadTilSaksbehandlingJobb: SendSøknadTilSaksbehandlingJobb by lazy {
        SendSøknadTilSaksbehandlingJobb(
            søknadRepo = søknadRepo,
            saksbehandlingKlient = saksbehandlingKlient,
            clock = clock,
            sikkerlogg = sikkerlogg,
        )
    }
}
