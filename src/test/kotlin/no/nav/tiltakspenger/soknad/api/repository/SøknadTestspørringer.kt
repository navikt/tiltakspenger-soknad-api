package no.nav.tiltakspenger.soknad.api.repository

import kotliquery.queryOf
import kotliquery.sessionOf
import no.nav.tiltakspenger.libs.common.JournalpostId
import no.nav.tiltakspenger.libs.common.SøknadId
import no.nav.tiltakspenger.soknad.api.domain.toSøknadDbJson
import no.nav.tiltakspenger.soknad.api.soknad.MottattSøknad
import no.nav.tiltakspenger.soknad.api.soknad.toSpørsmålsbesvarelserDbJson
import no.nav.tiltakspenger.soknad.api.vedlegg.vedleggDbJson
import javax.sql.DataSource

/**
 * Leser hele søknaden rett fra tabellen, slik at testene kan sjekke det repoet har lagret.
 * Repoet har bare lesemodellene jobbene trenger, og skal ikke få en bred lesemetode bare for testenes skyld.
 */
fun DataSource.hentSøknad(søknadId: SøknadId): MottattSøknad? = sessionOf(this).use { session ->
    session.run(
        queryOf(
            """
            SELECT id, versjon, søknad, søknadSpm, vedlegg, acr, fnr, fornavn, etternavn,
                   sendt_til_vedtak, journalført, journalpostId, opprettet, saksnummer
            FROM søknad
            WHERE id = :id
            """.trimIndent(),
            mapOf("id" to søknadId.toString()),
        ).map { row ->
            MottattSøknad(
                id = SøknadId.fromString(row.string("id")),
                versjon = row.string("versjon"),
                søknad = row.stringOrNull("søknad")?.toSøknadDbJson(),
                søknadSpm = row.string("søknadSpm").toSpørsmålsbesvarelserDbJson(),
                vedlegg = row.string("vedlegg").vedleggDbJson(),
                acr = row.string("acr"),
                fnr = row.string("fnr"),
                fornavn = row.stringOrNull("fornavn"),
                etternavn = row.stringOrNull("etternavn"),
                sendtTilVedtak = row.localDateTimeOrNull("sendt_til_vedtak"),
                journalført = row.localDateTimeOrNull("journalført"),
                journalpostId = row.stringOrNull("journalpostId")?.let(::JournalpostId),
                opprettet = row.localDateTime("opprettet"),
                saksnummer = row.stringOrNull("saksnummer"),
            )
        }.asSingle,
    )
}

/**
 * Gjør søknaden til en arena-søknad uten saksnummer, slik eldre søknader ligger i databasen.
 * Domenet kjenner ikke lenger eieren, så testene setter den rett i tabellen.
 */
fun DataSource.markerSomArenasøknad(søknadId: SøknadId) {
    sessionOf(this).use { session ->
        session.run(
            queryOf(
                "UPDATE søknad SET eier = 'arena', saksnummer = NULL WHERE id = :id",
                mapOf("id" to søknadId.toString()),
            ).asUpdate,
        )
    }
}
