package net.bestia.zone.cluster.persistence

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import jakarta.annotation.PreDestroy
import org.springframework.stereotype.Component
import java.sql.Timestamp
import java.time.Instant
import java.util.Calendar
import java.util.TimeZone
import javax.sql.DataSource

/**
 * A database connection only this node's heartbeat uses. From the shared pool it would wait behind whoever holds all
 * the connections, and a healthy node that misses its heartbeats stops its own world.
 */
@Component
class HeartbeatConnection(private val shared: DataSource) {

  private val pool = lazy { openPool() }

  /** @return false when no row of [nodeId] has this [incarnation] */
  fun beat(nodeId: Int, incarnation: Long, now: Instant): Boolean {
    pool.value.connection.use { connection ->
      // A connection that died without a word would otherwise hold up every later heartbeat, too.
      connection.setNetworkTimeout(Runnable::run, TIMEOUT_MILLIS)

      connection.prepareStatement(BEAT).use { statement ->
        statement.setTimestamp(1, Timestamp.from(now), Calendar.getInstance(UTC))
        statement.setInt(2, nodeId)
        statement.setLong(3, incarnation)

        return statement.executeUpdate() == 1
      }
    }
  }

  @PreDestroy
  fun close() {
    if (pool.isInitialized()) pool.value.close()
  }

  private fun openPool(): HikariDataSource {
    val config = HikariConfig()
    shared.unwrap(HikariDataSource::class.java).copyStateTo(config)
    config.poolName = "heartbeat"
    config.minimumIdle = 1
    config.maximumPoolSize = 1
    config.connectionTimeout = TIMEOUT_MILLIS.toLong()

    return HikariDataSource(config)
  }

  private companion object {
    /** Shorter than `ClusterConfig.heartbeatInterval`, so a lost connection costs one heartbeat. */
    const val TIMEOUT_MILLIS = 1_500
    const val BEAT = "update cluster_node set beat = beat + 1, heartbeat_at = ? where node_id = ? and incarnation = ?"

    val UTC: TimeZone = TimeZone.getTimeZone("UTC")
  }
}
