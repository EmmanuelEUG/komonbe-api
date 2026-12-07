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
            applyIdempotentMigrations()
        }
    }

    private fun applyIdempotentMigrations() {
        val conn = currentJdbcConnection()
        if (isRefundSchemaMigrated(conn)) return

        val statements = listOf(
            "ALTER TABLE bookings ADD COLUMN IF NOT EXISTS refund_reference VARCHAR(64) UNIQUE",
            "ALTER TABLE bookings ADD COLUMN IF NOT EXISTS refund_qr_payload TEXT",
            "ALTER TABLE bookings ADD COLUMN IF NOT EXISTS refunded_at TIMESTAMP WITH TIME ZONE",
            "ALTER TABLE bookings DROP CONSTRAINT IF EXISTS bookings_status_check",
            """
            ALTER TABLE bookings ADD CONSTRAINT bookings_status_check
            CHECK (status IN ('RESERVED', 'PENDING_PAYMENT', 'PAID', 'REFUND_PENDING', 'REFUNDED', 'FAILED', 'CANCELLED'))
            """.trimIndent(),
            "DROP INDEX IF EXISTS uq_active_booking_route_passenger",
            """
            CREATE UNIQUE INDEX IF NOT EXISTS uq_active_booking_route_passenger
            ON bookings (route_id, passenger_id)
            WHERE status IN ('RESERVED', 'PENDING_PAYMENT', 'PAID', 'REFUND_PENDING')
            """.trimIndent(),
        )
        conn.createStatement().use { stmt ->
            statements.forEach { sql -> stmt.execute(sql) }
        }
    }

    private fun isRefundSchemaMigrated(conn: Connection): Boolean {
        val checkSql = """
            SELECT
                (SELECT COUNT(*) FROM information_schema.columns
                 WHERE table_schema = 'public' AND table_name = 'bookings'
                   AND column_name IN ('refund_reference', 'refund_qr_payload', 'refunded_at')) = 3
                AND COALESCE((SELECT pg_get_constraintdef(oid) FROM pg_constraint
                              WHERE conrelid = 'public.bookings'::regclass
                                AND conname = 'bookings_status_check' LIMIT 1), '') LIKE '%REFUND_PENDING%'
                AND COALESCE((SELECT pg_get_constraintdef(oid) FROM pg_constraint
                              WHERE conrelid = 'public.bookings'::regclass
                                AND conname = 'bookings_status_check' LIMIT 1), '') LIKE '%REFUNDED%'
                AND COALESCE((SELECT indexdef FROM pg_indexes
                              WHERE schemaname = 'public' AND tablename = 'bookings'
                                AND indexname = 'uq_active_booking_route_passenger' LIMIT 1), '') LIKE '%REFUND_PENDING%'
        """.trimIndent()
        return conn.createStatement().use { stmt ->
            stmt.executeQuery(checkSql).use { rs ->
                rs.next() && rs.getBoolean(1)
            }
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
