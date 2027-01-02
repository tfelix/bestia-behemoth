package net.bestia.zone.architecture

import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.readText
import kotlin.io.path.relativeTo
import kotlin.test.assertEquals

/**
 * Pins the threads the zone runs on. Anything else that needs time runs on one of them: on the tick
 * (`World.post`), on an account's inbox, as a DB job, or from a `@Scheduled` sweep.
 */
class ThreadingRulesTest {

  /** The only places allowed to start threads, each with what it runs. */
  private val threadOwners = mapOf(
    "engine/ZoneEngine.kt" to "the tick thread, which owns the world",
    "ecs/core/SystemScheduler.kt" to "parallel waves, which run while the tick thread waits",
    "message/AccountInbox.kt" to "the IO lane for handlers that need the database",
    "persistence/AsyncJobExecutor.kt" to "database writes, ordered per owner",
    "world/stream/ChunkWorkers.kt" to "terrain encoding, which never touches the world",
    "socket/SocketServer.kt" to "the Netty server",
    "socket/HandshakeLane.kt" to "login token checks, which ask the bus and must not block a Netty event loop",
    "cluster/NodeHeartbeat.kt" to "this node's heartbeat, which must go on while the tick is busy",
    "cluster/move/CellMove.kt" to "giving cells away, which waits for all database writes and for the other node",
    "cluster/move/CellAdoption.kt" to "loading cells another node gave, which reads the database and must not block the link",
    "prose/TextJobBootRunner.kt" to "writing the world's texts beside the game on a cluster node, which takes hours",
    "cluster/LostNodeExit.kt" to "stopping a node that lost its id, which the heartbeat thread it runs on cannot do",
    "cartography/tile/TileRenderPool.kt" to "map tile rendering, which never touches the world",
    "cartography/tile/TileBake.kt" to "map tile prerendering, which never touches the world",
    "navigation/region/WaySearches.kt" to "searching the water and terrain grid, which never touches the world",
    "boot/SyncTypeScanAhead.kt" to "one classpath scan while Spring starts, before there is a world",
    "engine/TickWatch.kt" to "noticing a stuck tick, which may hold up every other thread",
    "engine/WorldEndRestart.kt" to "stopping the zone after a world end, which the scheduler it ran on cannot do",
  )

  private val startsThreads = Regex("""Executors\.|ScheduledExecutorService|ForkJoinPool\(|[^\w.]Thread\(|@Async|\bthread\(""")

  @Test
  fun `only the known thread owners start threads`() {
    val root = Path.of("src/main/kotlin/net/bestia/zone")

    val offenders = Files.walk(root).use { paths ->
      paths
        .filter { it.extension == "kt" }
        .filter { file -> file.readText().lineSequence().any { line -> isCode(line) && startsThreads.containsMatchIn(line) } }
        .map { it.relativeTo(root).invariantSeparatorsPathString }
        .filter { it !in threadOwners }
        .toList()
    }

    assertEquals(emptyList(), offenders)
  }

  private fun isCode(line: String): Boolean {
    val trimmed = line.trimStart()
    return !trimmed.startsWith("*") && !trimmed.startsWith("//") && !trimmed.startsWith("/*")
  }
}
