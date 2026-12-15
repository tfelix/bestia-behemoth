package net.bestia.zone.pantheon

import net.bestia.zone.pantheon.persistence.SecondPatron
import net.bestia.zone.pantheon.persistence.SecondPatronRepository
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import org.springframework.boot.CommandLineRunner
import org.springframework.context.event.EventListener
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

/**
 * The forgotten gods that towns took in besides their own. A town keeps its own god, feasts and customs; the second
 * god gets a side idol and its blessing. Read on the tick whenever a temple is served or a master blessed, so the
 * rows are mirrored in memory, loaded at boot: a first load on the tick would be SQL there.
 */
@Component
@Order(117)
class SecondPatrons(
  private val repository: SecondPatronRepository,
  private val worldService: WorldService,
  private val clock: Clock = Clock.systemUTC(),
) : CommandLineRunner {

  /** Each town's second god, by deity index. */
  private val deities = ConcurrentHashMap<Int, Int>()

  @Volatile
  private var loaded = false

  override fun run(vararg args: String?) = ensureLoaded()

  /** The second god of [town], or null for a town that keeps only its own. */
  fun of(town: Int): TownPatron? {
    ensureLoaded()
    val deity = deities[town] ?: return null
    val domain = worldService.generated.world.chronicle.deities.getOrNull(deity)?.domain ?: return null

    return TownPatron(town, deity, domain, sacredSpecies = null)
  }

  /** @return false when [town] took in a second god already: it takes in only one */
  @Transactional
  fun record(town: Int, deity: Int): Boolean {
    ensureLoaded()
    if (deities.containsKey(town)) return false

    repository.save(SecondPatron(town, deity, clock.instant()))
    afterCommit { deities[town] = deity }

    return true
  }

  /** The rows of the old world are wiped by [TempleWipe], so the new world starts with none to load. */
  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    deities.clear()
    loaded = true
  }

  private fun ensureLoaded() {
    if (loaded) return
    synchronized(this) {
      if (loaded) return
      repository.findAll().forEach { deities[it.town] = it.deity }
      loaded = true
    }
  }
}
