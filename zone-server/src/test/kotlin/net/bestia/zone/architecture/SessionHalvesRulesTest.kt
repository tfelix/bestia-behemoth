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
 * A connection has two halves. The socket, the outbox and the chunk stream stay on the node the client is
 * connected to. Which master and entity the account plays is known where that entity is simulated, which in a
 * cluster can be another node. So the first half must not ask the second.
 */
class SessionHalvesRulesTest {

  private val connectionSide = listOf("socket/", "message/", "world/stream/")

  private val playState = "import net.bestia.zone.session.ConnectionInfoService"

  @Test
  fun `the connection side does not read what the account plays`() {
    val root = Path.of("src/main/kotlin/net/bestia/zone")
    val asking = Files.walk(root).use { paths ->
      paths.filter { it.extension == "kt" }
        .map { it.relativeTo(root).invariantSeparatorsPathString to it.readText() }
        .filter { (file, text) -> connectionSide.any(file::startsWith) && playState in text }
        .map { (file, _) -> file }
        .toList()
    }

    assertEquals(emptyList(), asking)
  }
}
