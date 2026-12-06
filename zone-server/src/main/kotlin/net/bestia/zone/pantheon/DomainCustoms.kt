package net.bestia.zone.pantheon

import net.bestia.worldgen.core.Domain
import net.bestia.worldgen.core.Domain.*
import net.bestia.zone.world.time.Season

/**
 * What a god's domain means in play: when its feast falls and what its priests bless.
 *
 * Kept in the zone rather than on worldgen's [Domain], whose fields feed the history's catalogue digest.
 */
object DomainCustoms {

  class Customs(val feastSeason: Season, val blessing: BlessingTheme)

  fun of(domain: Domain): Customs {
    return Customs(feastSeasonOf(domain), blessingOf(domain))
  }

  private fun feastSeasonOf(domain: Domain): Season {
    return when (domain) {
      LOVE, HEALING, TRADE, FATE, TRICKERY -> Season.SPRING
      SUN, WAR, SEA, SKY, REVELRY -> Season.SUMMER
      HARVEST, HUNT, CRAFT, WISDOM, JUSTICE -> Season.FALL
      DEATH, HEARTH, NIGHT, MOON -> Season.WINTER
    }
  }

  private fun blessingOf(domain: Domain): BlessingTheme {
    return when (domain) {
      WAR, HUNT, SKY -> BlessingTheme.VALOR
      HEALING, HARVEST, HEARTH, LOVE -> BlessingTheme.VIGOR
      WISDOM, FATE, MOON, NIGHT -> BlessingTheme.INSIGHT
      TRADE, TRICKERY, REVELRY, CRAFT -> BlessingTheme.FORTUNE
      DEATH, SUN, SEA, JUSTICE -> BlessingTheme.WARD
    }
  }
}
