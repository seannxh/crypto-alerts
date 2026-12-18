package com.sean.cryptoalerts

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Path
import kotlin.system.exitProcess

/**
 * Runs a local PostgreSQL for development: ./gradlew devDatabase
 *
 * It needs no Docker and no install. The data lives in the .dev-db folder, so accounts and
 * alerts are still there the next time you start it. It listens on this machine only and has no
 * password, so it is for your own computer and nothing else. Stop it with Ctrl+C.
 *
 * The default port is 5432, which the app uses unless told otherwise. If another PostgreSQL
 * already uses that port, pick another: ./gradlew devDatabase -PdbPort=5433
 * and start the app with DB_URL=jdbc:postgresql://localhost:5433/cryptoalerts
 */
fun main(args: Array<String>) {
    val port = args.firstOrNull()?.toIntOrNull() ?: 5432

    // Check first, so a busy port gives a clear message and not a wall of database logs.
    try {
        ServerSocket(port, 1, InetAddress.getLoopbackAddress()).close()
    } catch (_: Exception) {
        System.err.println(
            "Port $port is already in use, maybe by another PostgreSQL on this machine. " +
                "Try: ./gradlew devDatabase -PdbPort=${port + 1}  and start the app with " +
                "DB_URL=jdbc:postgresql://localhost:${port + 1}/cryptoalerts",
        )
        exitProcess(1)
    }

    val server = EmbeddedPostgres.builder()
        .setPort(port)
        .setDataDirectory(Path.of(".dev-db"))
        .setCleanDataDirectory(false)
        .start()

    server.postgresDatabase.connection.use { connection ->
        connection.createStatement().use { statement ->
            val hasRole = statement.executeQuery("SELECT 1 FROM pg_roles WHERE rolname = 'cryptoalerts'").use { it.next() }
            if (!hasRole) statement.execute("CREATE ROLE cryptoalerts LOGIN")
            val hasDatabase = statement.executeQuery("SELECT 1 FROM pg_database WHERE datname = 'cryptoalerts'").use { it.next() }
            if (!hasDatabase) statement.execute("CREATE DATABASE cryptoalerts OWNER cryptoalerts")
        }
    }

    Runtime.getRuntime().addShutdownHook(Thread { server.close() })
    println("PostgreSQL is running on localhost:$port (database cryptoalerts). Press Ctrl+C to stop it.")
    Thread.currentThread().join()
}
