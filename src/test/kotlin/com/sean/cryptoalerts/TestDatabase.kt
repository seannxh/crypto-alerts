package com.sean.cryptoalerts

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.flywaydb.core.Flyway
import org.springframework.boot.test.util.TestPropertyValues
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.test.context.ContextConfiguration
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource

/**
 * One real PostgreSQL for the whole test run. It runs inside the test process, so there is no
 * Docker and nothing to install. It starts the first time a test asks for it and stops when
 * the tests finish.
 */
object TestDatabase {

    private val postgres: EmbeddedPostgres by lazy {
        EmbeddedPostgres.builder().start().also { server ->
            Runtime.getRuntime().addShutdownHook(Thread { server.close() })
        }
    }

    private val counter = AtomicInteger()

    /** The address a Spring context connects to. Tests that start the whole app share this database. */
    fun jdbcUrl(): String = postgres.getJdbcUrl("postgres", "postgres")

    /**
     * A brand new, empty database with the real migrations applied, for tests that talk to the
     * repositories directly. Each call gets its own, so tests can't see each other's rows.
     */
    fun freshDataSource(): DataSource {
        val name = "test_${counter.incrementAndGet()}"
        postgres.postgresDatabase.connection.use { connection ->
            connection.createStatement().use { it.execute("CREATE DATABASE $name") }
        }
        val dataSource = postgres.getDatabase("postgres", name)
        Flyway.configure().dataSource(dataSource).load().migrate()
        return dataSource
    }
}

/** Points a Spring test context at the shared test database. */
class EmbeddedPostgresInitializer : ApplicationContextInitializer<ConfigurableApplicationContext> {
    override fun initialize(context: ConfigurableApplicationContext) {
        TestPropertyValues.of(
            "spring.datasource.url=${TestDatabase.jdbcUrl()}",
            "spring.datasource.username=postgres",
            "spring.datasource.password=",
        ).applyTo(context)
    }
}

/** Put this on a @SpringBootTest class so the whole app runs against the embedded PostgreSQL. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@ContextConfiguration(initializers = [EmbeddedPostgresInitializer::class])
annotation class UsesDatabase
