package net.bestia.zone.cards.match

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cards.CardsConfig
import org.springframework.stereotype.Component

/**
 * Loads the card table module once at boot. A build without the module still boots, with card matches off: the
 * Gradle build must not need a Rust toolchain.
 */
@Component
class CardTableLoader(config: CardsConfig) {

  /** Null while card matches are off. */
  val table: CardTable? = if (config.matchesEnabled) load() else null

  private fun load(): CardTable? {
    val wasm = javaClass.getResourceAsStream(MODULE)?.use { it.readBytes() }
    if (wasm == null) {
      LOG.warn { "No card table module at $MODULE, so card matches are off. Run bestiarium/crates/table/build.sh." }
      return null
    }
    val table = CardTable(wasm)
    val rules = table.rules()
    LOG.info { "Card matches deal ${rules.name}, rules ${rules.hash}" }
    return table
  }

  companion object {
    const val MODULE = "/bestiarium/bestiarium_table.wasm"
    private val LOG = KotlinLogging.logger { }
  }
}
