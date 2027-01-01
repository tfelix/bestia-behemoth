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
 * In a cluster every node runs every `@Scheduled` job. A job that must happen once asks a lease; a new job has
 * to say which kind it is.
 */
class ScheduledJobRulesTest {

  /** Jobs every node runs for itself, each with what keeps them apart. */
  private val perNode = mapOf(
    "cartography/MapPrerender.kt#report" to "it logs how far this node's own prerender job is",
    "cards/match/CardMatchService.kt#tick" to "it runs the clocks of the card matches held in this node's memory",
    "cluster/relay/HeldClients.kt#endHolds" to "it ends the holds of clients connected to this node",
    "cluster/relay/RelayingClientInbound.kt#tellOwedDisconnects" to "it tells other nodes about connections that ended on this node",
    "cluster/handoff/HandoffClock.kt#round" to "it gives this node's entities to the node whose ground they stand on",
    "cluster/presence/PlayersFeed.kt#round" to "it tells other nodes which accounts play on this node",
    "cluster/ghost/GhostClock.kt#round" to "it copies this node's border entities to its neighbours",
    "cluster/watch/LostOwners.kt#tellAgain" to "it tells other nodes what this node's players hold",
    "webclient/PresenceHeartbeat.kt#beat" to "it registers the accounts connected to this node",
    "doomsday/withering/CorruptionLayerSource.kt#announceChanges" to "it marks this node's ground overlay dirty",
    "worldevent/creature/EventCreatureCensus.kt#round" to "it tells other nodes which event creatures this node simulates",
    "questgen/ecs/VengeanceShades.kt#walk" to "it raises the shades of the fields on this node's own ground",
    "cluster/move/NodeLoads.kt#round" to "it measures this node's own load and tells it to the others",
    "control/DrivenWithoutMaster.kt#round" to "it looks at the sessions of this node",
    "control/MastersWithoutPlayer.kt#round" to "it looks at the masters in this node's own world",
    "cluster/handoff/SessionCancels.kt#retry" to "it repeats what this node owes other nodes",
    "cluster/news/NodeNewsClock.kt#round" to "it confirms and repeats the news between this node and each other node",
    "worldevent/MastersElsewhere.kt#round" to "it tells other nodes where this node's masters stand",
    "worldevent/creature/EventOrders.kt#round" to "it sends this node's own orders to the nodes they are for",
    "doomsday/withering/WitheringUpkeep.kt#run" to "it exchanges the corruption and keeps the Withering on this node's ground",
    "faction/advantage/FactionAdvantages.kt#refreshScheduled" to "it reads the database into this node's memory",
    "faction/influence/FactionInfluence.kt#refreshScheduled" to "it reads the database into this node's memory",
    "gamelog/GameLogWriter.kt#flushSoon" to "it writes the events that happened on this node",
    "guild/GuildExpLedger.kt#flush" to "it adds the EXP gathered on this node to the guild's row, under a row lock",
    "trade/TradeService.kt#expireUnanswered" to "it ends trade requests held in this node's memory",
    "worldevent/alpha/DenHunting.kt#flush" to "it writes the dens this node saw hunted",
    "worldevent/gm/GmManaLayer.kt#sendAll" to "it sends to the GMs connected to this node",
  )

  private val scheduledFunction = Regex("""@Scheduled\([^\n]*\n(?:\s*(?:@|//|/?\*)[^\n]*\n)*\s*fun (\w+)\([^\n]*\n(.*?)\n  \}""", RegexOption.DOT_MATCHES_ALL)

  @Test
  fun `a scheduled job asks a lease or is known to be per node`() {
    val withoutLease = scheduledJobs().filterNot { "leases.holds(" in it.body }.map { it.name }

    assertEquals(perNode.keys, withoutLease.toSet())
  }

  /** Guards the rule above: a job written in a shape the pattern misses would pass it unseen. */
  @Test
  fun `every scheduled annotation is recognised as a job`() {
    val annotations = sources().sumOf { (_, text) -> Regex("""^\s*@Scheduled\(""", RegexOption.MULTILINE).findAll(text).count() }

    assertEquals(annotations, scheduledJobs().size)
  }

  /** They run up to ten times a second, and on the shared thread each would wait for the queries of the jobs before it. */
  @Test
  fun `the rounds between the nodes of a cluster have a thread of their own`() {
    val onSharedThread = Regex("""@Scheduled\((?![^\n]*SchedulingConfig\.CLUSTER_CLOCKS)""")
    val shared = sources().filter { (file, text) -> file.startsWith("cluster/") && onSharedThread.containsMatchIn(text) }

    assertEquals(listOf("cluster/move/CellBalancer.kt"), shared.map { it.first })
  }

  private class Job(val name: String, val body: String)

  private fun scheduledJobs(): List<Job> {
    return sources().flatMap { (file, text) ->
      scheduledFunction.findAll(text).map { Job("$file#${it.groupValues[1]}", it.groupValues[2]) }
    }
  }

  private fun sources(): List<Pair<String, String>> {
    val root = Path.of("src/main/kotlin/net/bestia/zone")

    return Files.walk(root).use { paths ->
      paths
        .filter { it.extension == "kt" }
        .map { it.relativeTo(root).invariantSeparatorsPathString to it.readText() }
        .toList()
    }
  }
}
