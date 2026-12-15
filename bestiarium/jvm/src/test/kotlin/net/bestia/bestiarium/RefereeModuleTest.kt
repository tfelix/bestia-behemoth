package net.bestia.bestiarium

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Needs the module from `bestiarium/crates/referee/build.sh`. Without it the tests are skipped on a developer's machine,
 * because the Gradle build must not need a Rust toolchain. CI builds the module first and must not skip.
 */
class RefereeModuleTest {
    private val json = jacksonObjectMapper()
    private val recorded: JsonNode = json.readTree(File(BESTIARIUM_DIR, "vectors/first-signed-match.json"))
    private lateinit var referee: BestiariumModule

    @BeforeEach
    fun loadModule() {
        val wasm = File(BESTIARIUM_DIR, "target/wasm32-unknown-unknown/release/bestiarium_referee.wasm")
        assumeTrue(wasm.exists() || RUNS_IN_CI, "run bestiarium/crates/referee/build.sh first")
        referee = BestiariumModule(wasm.readBytes())
    }

    @Test
    fun `the module referees the rules of the recorded match`() {
        val rules = ask(mapOf("op" to "rules"))

        assertEquals("First Hunt", rules["name"].asText())
        assertEquals(recorded["setup"]["rules_hash"], rules["hash"])
    }

    @Test
    fun `the recorded match ends with its result`() {
        val opened = open(id = 1)
        assertEquals("first", opened["verdict"]["running"]["awaited"].asText())

        var status = opened
        for (entry in recorded["entries"]) {
            assertTrue(status["result"].isNull, "the match ended early: $status")
            status = ask(mapOf("op" to "receive", "id" to 1, "entry" to entry, "now" to START + 10))
            assertTrue(status["refused"].isNull, "refused: $status")
        }

        assertEquals(recorded["outcome"], status["result"])
        assertEquals(recorded["entries"].size(), status["entries"].asInt())
    }

    @Test
    fun `a master who sends nothing loses at the deadline`() {
        open(id = 2)

        val status = ask(mapOf("op" to "verdict", "id" to 2, "now" to START + BANK_MS))

        assertEquals("first", status["verdict"]["timed_out"].asText())
        assertEquals("second", status["result"]["won"].asText())
    }

    private fun open(id: Int): JsonNode = ask(
        mapOf(
            "op" to "open",
            "id" to id,
            "setup" to recorded["setup"],
            "beacon" to recorded["beacon"],
            "clock" to mapOf("bank_ms" to BANK_MS, "increment_ms" to 5_000),
            "now" to START,
        ),
    )

    private fun ask(request: Map<String, Any>): JsonNode =
        json.readTree(referee.call(json.writeValueAsString(request)))

    private companion object {
        // Gradle runs the tests in the module directory, `bestiarium/jvm`.
        val BESTIARIUM_DIR = File("..")
        val RUNS_IN_CI = System.getenv("CI") != null
        const val START = 1_000L
        const val BANK_MS = 60_000L
    }
}
