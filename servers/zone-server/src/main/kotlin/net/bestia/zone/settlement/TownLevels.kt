package net.bestia.zone.settlement

import org.springframework.stereotype.Component

/**
 * The level each player town has reached. The gold that funds a level is given as a town work, which lives above
 * this package, so the works tell this one what they funded.
 */
@Component
class TownLevels {

  private var funded: (Town) -> TownLevel = { TownLevel.VILLAGE }

  fun onFunding(source: (Town) -> TownLevel) {
    funded = source
  }

  fun of(town: Town): TownLevel {
    return TownLevel.reached(funded(town), town.size.points)
  }
}
