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

  /** @param favoured the offerings that count double in the feast contest */
  class Customs(val feastSeason: Season, val blessing: BlessingTheme, val favoured: OfferingKind)

  fun of(domain: Domain): Customs {
    return Customs(feastSeasonOf(domain), blessingOf(domain), favouredOf(domain))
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

  private fun favouredOf(domain: Domain): OfferingKind {
    return when (domain) {
      HARVEST, HEARTH, REVELRY, LOVE, SEA -> OfferingKind.FOOD
      WAR, HUNT, SKY -> OfferingKind.AMMO
      CRAFT, TRADE, JUSTICE, SUN, DEATH -> OfferingKind.MATERIAL
      HEALING, WISDOM, FATE, MOON, NIGHT, TRICKERY -> OfferingKind.REMEDY
    }
  }
}
