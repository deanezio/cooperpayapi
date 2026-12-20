package com.cooperpay.gateway.db

import com.cooperpay.gateway.config.GatewayConfig
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.io.Closeable
import java.sql.Connection
import javax.sql.DataSource

class DatabaseFactory(private val config: GatewayConfig) : Closeable {
    private val hikariDataSource: HikariDataSource

    val dataSource: DataSource
        get() = hikariDataSource

    val engineName: String = if (config.databaseUrl.startsWith("jdbc:postgresql:", ignoreCase = true)) {
        "PostgreSQL"
    } else {
        "H2 (PostgreSQL Mode)"
    }

    init {
        val hikariConfig = HikariConfig().apply {
            jdbcUrl = config.databaseUrl
            username = config.databaseUser
            password = config.databasePassword
            maximumPoolSize = config.maxPoolSize
            isAutoCommit = true
            driverClassName = if (config.databaseUrl.startsWith("jdbc:postgresql:", ignoreCase = true)) {
                "org.postgresql.Driver"
            } else {
                "org.h2.Driver"
            }
            validate()
        }
        hikariDataSource = HikariDataSource(hikariConfig)
        initializeSchema()
    }

    private fun initializeSchema() {
        val schemaStream = this::class.java.classLoader.getResourceAsStream("db/schema.sql")
            ?: error("Could not locate db/schema.sql on classpath")
        val rawSql = schemaStream.bufferedReader().use { it.readText() }
        val statements = rawSql
            .lineSequence()
            .filterNot { it.trim().startsWith("--") }
            .joinToString("\n")
            .split(";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        hikariDataSource.connection.use { conn ->
            conn.createStatement().use { stmt ->
                for (sql in statements) {
                    stmt.execute(sql)
                }
            }
        }
    }

    fun <T> withConnection(block: (Connection) -> T): T =
        hikariDataSource.connection.use(block)

    fun <T> inTransaction(block: (Connection) -> T): T {
        return hikariDataSource.connection.use { conn ->
            val previousAutoCommit = conn.autoCommit
            conn.autoCommit = false
            try {
                val result = block(conn)
                conn.commit()
                result
            } catch (ex: Throwable) {
                runCatching { conn.rollback() }
                throw ex
            } finally {
                conn.autoCommit = previousAutoCommit
            }
        }
    }

    fun isHealthy(): Boolean = runCatching {
        hikariDataSource.connection.use { conn ->
            conn.prepareStatement("SELECT 1").use { ps ->
                ps.executeQuery().use { rs -> rs.next() }
            }
        }
    }.getOrDefault(false)

    override fun close() {
        if (!hikariDataSource.isClosed) {
            hikariDataSource.close()
        }
    }
}
