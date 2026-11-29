package net.bestia.zone.faction.sense

import net.bestia.worldgen.core.Faction
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.EnumMap
import java.util.concurrent.atomic.AtomicLong

/** The rally point each Order's members see on the map. A new rally replaces the old one. Tick thread only. */
@Component
class FactionRallies(
  private val clock: Clock = Clock.systemUTC(),
) {

  /** [id] tells two rallies apart, so a member is sent each one once. Position in map metres. */
  data class Rally(val id: Long, val eastMetres: Double, val northMetres: Double, val caller: String, val until: Instant)

  private val ids = AtomicLong()
  private val rallies = EnumMap<Faction, Rally>(Faction::class.java)

  fun call(faction: Faction, eastMetres: Double, northMetres: Double, caller: String) {
    rallies[faction] = Rally(ids.incrementAndGet(), eastMetres, northMetres, caller, clock.instant().plus(LASTS))
  }

  fun activeFor(faction: Faction): Rally? {
    return rallies[faction]?.takeIf { it.until.isAfter(clock.instant()) }
  }

  fun secondsLeft(rally: Rally): Int {
    return Duration.between(clock.instant(), rally.until).seconds.toInt().coerceAtLeast(0)
  }

  private companion object {
    val LASTS: Duration = Duration.ofHours(1)
  }
}
