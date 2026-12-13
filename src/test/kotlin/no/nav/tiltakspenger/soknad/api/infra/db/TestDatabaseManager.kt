package no.nav.tiltakspenger.soknad.api.infra.db

import no.nav.tiltakspenger.libs.persistering.test.common.TestDatabaseConfig
import javax.sql.DataSource
import no.nav.tiltakspenger.libs.persistering.test.common.TestDatabaseManager as LibsTestDatabaseManager

class TestDatabaseManager(
    config: TestDatabaseConfig = TestDatabaseConfig(),
) {
    private val delegate = LibsTestDatabaseManager(
        config = config,
        idGeneratorsFactory = { },
    )

    fun withMigratedDb(
        runIsolated: Boolean = false,
        test: (DataSource) -> Unit,
    ) {
        delegate.withMigratedDb(runIsolated = runIsolated) { _, _, _ ->
            test(delegate.dataSource(runIsolated))
        }
    }
}

val testDatabaseManager = TestDatabaseManager()
