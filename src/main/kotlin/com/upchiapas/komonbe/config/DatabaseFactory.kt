package com.upchiapas.komonbe.config

import com.upchiapas.komonbe.infrastructure.outbound.persistence.tables.ContactMessagesTable
import com.upchiapas.komonbe.infrastructure.outbound.persistence.tables.UserDevicesTable
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.jetbrains.exposed.sql.transactions.experimental.newSuspendedTransaction
import org.jetbrains.exposed.sql.transactions.transaction
import java.sql.Connection

/**
 * Configures HikariCP + Exposed JDBC access to PostgreSQL 16 + PostGIS 3.4.
 */
object DatabaseFactory {
    private var dataSource: HikariDataSource? = null

    fun init(config: AppConfig) {
        val pool = HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = config.dbUrl
                username = config.dbUser
                password = config.dbPassword
                driverClassName = "org.postgresql.Driver"
                maximumPoolSize = 10
                isAutoCommit = false
                transactionIsolation = "TRANSACTION_REPEATABLE_READ"
                connectionTimeout = 3000
                validate()
            },
        )
        dataSource = pool
        Database.connect(pool)
        transaction {
            SchemaUtils.create(ContactMessagesTable, UserDevicesTable)
        }
    }

    /**
     * Checks whether PostgreSQL is reachable before startup when STORAGE_MODE=auto.
     */
    fun canConnect(config: AppConfig): Boolean {
        return runCatching {
            val probe = HikariDataSource(
                HikariConfig().apply {
                    jdbcUrl = config.dbUrl
                    username = config.dbUser
                    password = config.dbPassword
                    driverClassName = "org.postgresql.Driver"
                    maximumPoolSize = 1
                    connectionTimeout = 1500
                    initializationFailTimeout = 1500
                },
            )
            probe.connection.use { conn ->
                conn.isValid(2)
            }.also {
                probe.close()
            }
        }.getOrDefault(false)
    }

    fun close() {
        dataSource?.close()
        dataSource = null
    }

    suspend fun <T> dbQuery(block: suspend () -> T): T =
        newSuspendedTransaction(Dispatchers.IO) { block() }

    /**
     * Exposes the underlying JDBC connection inside an active Exposed transaction for parameterized PostGIS SQL.
     */
    fun currentJdbcConnection(): Connection =
        TransactionManager.current().connection.connection as Connection
}
