package net.bestia.zone.cluster

import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import jakarta.annotation.PreDestroy
import org.springframework.boot.autoconfigure.jdbc.JdbcConnectionDetails
import org.springframework.stereotype.Component
import java.sql.Connection
import java.sql.DriverManager
import java.time.Duration

/**
 * Lets one node boot at a time. A booting node changes the schema, creates the world on an empty database and
 * imports the content, and two nodes doing that at once would both create it.
 *
 * A MariaDB named lock, because it needs no table and so also covers the schema update. It lives on its own
 * connection: the database frees it when a node dies in the middle of its boot.
 */
@Component
class BootLock(
  private val database: JdbcConnectionDetails,
  private val config: ClusterConfig,
) {

  private var holding: Connection? = null

  @PostConstruct
  fun take() {
    // Only MariaDB has named locks. The tests run on H2, with one zone per database.
    if (!database.jdbcUrl.startsWith("jdbc:mariadb:")) return

    val connection = DriverManager.getConnection(database.jdbcUrl, database.username, database.password)
    try {
      if (!lockWithin(connection, Duration.ZERO)) {
        LOG.info { "Another node is booting; waiting up to ${config.bootLockWait} for it" }
        check(lockWithin(connection, config.bootLockWait)) {
          "Another node did not finish booting within ${config.bootLockWait}"
        }
      }
    } catch (e: Exception) {
      connection.close()
      throw e
    }
    holding = connection
  }

  private fun lockWithin(connection: Connection, wait: Duration): Boolean {
    connection.prepareStatement("select get_lock(concat('$NAME:', database()), ?)").use { statement ->
      statement.setLong(1, wait.seconds)
      statement.executeQuery().use { result ->
        return result.next() && result.getInt(1) == 1
      }
    }
  }

  /** Closing the connection is what frees the lock. */
  @PreDestroy
  fun release() {
    holding?.close()
    holding = null
  }

  private companion object {
    const val NAME = "bestia-zone-boot"

    val LOG = KotlinLogging.logger { }
  }
}
