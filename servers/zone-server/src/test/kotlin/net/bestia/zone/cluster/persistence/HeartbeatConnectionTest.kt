package net.bestia.zone.cluster.persistence

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.junit.jupiter.api.AfterEach
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HeartbeatConnectionTest {

  private val shared = HikariDataSource(
    HikariConfig().apply {
      jdbcUrl = "jdbc:h2:mem:heartbeat;DB_CLOSE_DELAY=-1"
      maximumPoolSize = 1
      connectionTimeout = 1_000
    }
  )
  private val heartbeat = HeartbeatConnection(shared)

  init {
    shared.connection.use { connection ->
      connection.createStatement().use {
        it.execute("drop table if exists cluster_node")
        it.execute("create table cluster_node (node_id int, incarnation bigint, beat bigint, heartbeat_at timestamp)")
        it.execute("insert into cluster_node values ($NODE, 2, 0, null)")
      }
    }
  }

  @AfterEach
  fun close() {
    heartbeat.close()
    shared.close()
  }

  @Test
  fun `the heartbeat goes on while the rest of the zone holds every connection`() {
    shared.connection.use {
      assertTrue(heartbeat.beat(NODE, incarnation = 2, Instant.now()))
      assertTrue(heartbeat.beat(NODE, incarnation = 2, Instant.now()))
    }

    assertEquals(2, beats())
  }

  @Test
  fun `only the running start of a node beats`() {
    assertFalse(heartbeat.beat(NODE, incarnation = 1, Instant.now()))

    assertEquals(0, beats())
  }

  private fun beats(): Int {
    shared.connection.use { connection ->
      connection.createStatement().use { statement ->
        val row = statement.executeQuery("select beat from cluster_node")
        row.next()
        return row.getInt(1)
      }
    }
  }

  private companion object {
    const val NODE = 7
  }
}
