package net.bestia.zone.architecture

import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.readText
import kotlin.io.path.relativeTo
import kotlin.test.assertEquals

/** A counter that starts at 1 gives the same id on every node of a cluster. Ids come from the zone's generator. */
class IdCounterRulesTest {

  private val needsItsOwnSlice = mapOf(
    "townsfolk/rumour/RumourRegistry.kt" to
      "a rumour's id is also its conversation topic, which is an Int; two nodes posting in one moment can collide",
  )

  private val idCounter = Regex("""val \w*[iI]ds? = AtomicLong\(""")

  @Test
  fun `no id is counted in memory`() {
    val counting = sources().filter { (_, text) -> idCounter.containsMatchIn(text) }.map { (file, _) -> file }

    assertEquals(needsItsOwnSlice.keys, counting.toSet())
  }

  private fun sources(): List<Pair<String, String>> {
    val root = Path.of("src/main/kotlin/net/bestia/zone")

    return Files.walk(root).use { paths ->
      paths.filter { it.extension == "kt" }
        .map { it.relativeTo(root).invariantSeparatorsPathString to it.readText() }
        .toList()
    }
  }
}
