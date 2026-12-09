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
 * In a cluster every node runs every `@Scheduled` job. A job that must happen once asks a lease first; a new
 * job has to say which kind it is.
 */
class ScheduledJobRulesTest {

  /** Jobs nobody has looked at yet for the cluster. The list only shrinks. */
  private val notDecidedYet = setOf(
    "companion/PresenceHeartbeat.kt#beat",
    "doomsday/DoomsdayDirector.kt#run",
    "doomsday/WorldEnd.kt#run",
    "doomsday/withering/CorruptionLayerSource.kt#announceChanges",
    "faction/advantage/FactionAdvantages.kt#refreshScheduled",
    "faction/covenant/CovenantJob.kt#run",
    "faction/influence/FactionInfluence.kt#refreshScheduled",
    "guild/GuildExpLedger.kt#flush",
    "questgen/ecs/VengeanceShades.kt#walk",
    "questgen/offer/QuestDirector.kt#run",
    "worldevent/WorldEventDirector.kt#run",
    "worldevent/alpha/DenHunting.kt#flush",
    "worldevent/gm/GmManaLayer.kt#sendAll",
    "worldevent/rare/RareBestiaHints.kt#hint",
  )

  /** Jobs every node runs for itself, each with what keeps them apart. */
  private val perNode = mapOf(
    "trade/TradeService.kt#expireUnanswered" to "it ends trade requests held in this node's memory",
  )

  private val scheduledFunction = Regex("""@Scheduled\([^\n]*\n(?:\s*(?:@|//|/?\*)[^\n]*\n)*\s*fun (\w+)\([^\n]*\n\s*([^\n]*)""")

  @Test
  fun `a scheduled job asks a lease before it does anything`() {
    val withoutLease = scheduledJobs().filterNot { it.firstStatement.startsWith("if (!leases.holds(") }.map { it.name }

    assertEquals(notDecidedYet + perNode.keys, withoutLease.toSet())
  }

  /** Guards the rule above: a job written in a shape the pattern misses would pass it unseen. */
  @Test
  fun `every scheduled annotation is recognised as a job`() {
    val annotations = sources().sumOf { (_, text) -> Regex("""^\s*@Scheduled\(""", RegexOption.MULTILINE).findAll(text).count() }

    assertEquals(annotations, scheduledJobs().size)
  }

  private class Job(val name: String, val firstStatement: String)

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
