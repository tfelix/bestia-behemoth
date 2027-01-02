package net.bestia.zone.cluster

import jakarta.annotation.PostConstruct
import net.bestia.zone.config.ZoneConfig
import org.springframework.stereotype.Component
import java.sql.Connection
import javax.sql.DataSource

/**
 * Reads this node id's row as soon as there is a database, seconds before [NodeRegistration] claims it. What the boot
 * takes in between counts as watching the row, so a start after a crash rarely has to wait.
 *
 * Plain SQL, because it runs before the schema update and so before JPA.
 */
@Component
class FirstLookAtNode(
  private val database: DataSource,
  private val zone: ZoneConfig,
  private val config: ClusterConfig,
) {

  /** @property atNanos [System.nanoTime] once [row] was read */
  data class Sighting(val row: ClusterNodeStore.NodeRow, val atNanos: Long)

  /** Null when there was no row yet. */
  final var sighting: Sighting? = null
    private set

  @PostConstruct
  fun look() {
    if (!config.nodeRegistration) return

    val row = database.connection.use { if (hasTable(it)) read(it) else null }
    sighting = row?.let { Sighting(it, System.nanoTime()) }
  }

  private fun hasTable(connection: Connection): Boolean {
    return connection.metaData.getTables(connection.catalog, null, TABLE, null).use { it.next() }
  }

  private fun read(connection: Connection): ClusterNodeStore.NodeRow? {
    connection.prepareStatement("select incarnation, beat, stopped from $TABLE where node_id = ?").use { statement ->
      statement.setInt(1, zone.shardId)
      statement.executeQuery().use { result ->
        if (!result.next()) return null

        return ClusterNodeStore.NodeRow(zone.shardId, result.getLong(1), result.getLong(2), result.getBoolean(3))
      }
    }
  }

  private companion object {
    const val TABLE = "cluster_node"
  }
}
