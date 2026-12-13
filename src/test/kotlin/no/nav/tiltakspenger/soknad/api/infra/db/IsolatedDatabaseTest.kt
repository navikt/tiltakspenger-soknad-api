package no.nav.tiltakspenger.soknad.api.infra.db

import org.junit.jupiter.api.parallel.ResourceAccessMode
import org.junit.jupiter.api.parallel.ResourceLock

/**
 * Markerer en test som kjører med `runIsolated = true`, dvs. med eksklusiv tilgang til den isolerte databasen som tømmes før testen.
 * JUnit serialiserer disse testene via `@ResourceLock`, mens øvrige tester kjører parallelt mot delt database.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@ResourceLock(value = ISOLATED_DATABASE_RESOURCE, mode = ResourceAccessMode.READ_WRITE)
annotation class IsolatedDatabaseTest

const val ISOLATED_DATABASE_RESOURCE = "tiltakspenger.isolated-database"
