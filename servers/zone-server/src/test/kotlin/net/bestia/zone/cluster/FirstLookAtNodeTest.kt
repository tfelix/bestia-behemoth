package net.bestia.zone.cluster

import net.bestia.zone.cluster.ClusterNodeStore.NodeRow
import net.bestia.zone.config.ZoneConfig
import org.springframework.jdbc.datasource.DriverManagerDataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FirstLookAtNodeTest {

  private val database = DriverManagerDataSource(
    "jdbc:h2:mem:first-look-${System.nanoTime()};DB_CLOSE_DELAY=-1;MODE=MariaDB;DATABASE_TO_LOWER=TRUE"
  )

  private fun look(config: ClusterConfig = ClusterConfig()): FirstLookAtNode.Sighting? {
    val zone = ZoneConfig(bestiaBaseSlotCount = 1, bestiaMaxSlotCount = 1, jwtAuthSecretKey = "secret", shardId = NODE)

    return FirstLookAtNode(database, zone, config).also { it.look() }.sighting
  }

  private fun execute(sql: String) {
    database.connection.use { connection -> connection.createStatement().use { it.execute(sql) } }
  }

  private fun createTable() {
    execute("create table cluster_node (node_id int primary key, incarnation bigint, beat bigint, stopped boolean)")
  }

  @Test
  fun `a database without a schema yet shows nothing`() {
    assertNull(look())
  }

  @Test
  fun `a node id that never started shows nothing`() {
    createTable()
    execute("insert into cluster_node values (${NODE + 1}, 1, 1, false)")

    assertNull(look())
  }

  @Test
  fun `the row is seen as it stands`() {
    createTable()
    execute("insert into cluster_node values ($NODE, 3, 17, false)")

    assertEquals(NodeRow(NODE, incarnation = 3, beat = 17, stopped = false), look()?.row)
  }

  @Test
  fun `nothing is read where nodes do not register`() {
    createTable()
    execute("insert into cluster_node values ($NODE, 3, 17, false)")

    assertNull(look(ClusterConfig(nodeRegistration = false)))
  }

  private companion object {
    const val NODE = 7
  }
}
