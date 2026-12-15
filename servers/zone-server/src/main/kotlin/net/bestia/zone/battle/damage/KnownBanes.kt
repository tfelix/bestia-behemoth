package net.bestia.zone.battle.damage

import net.bestia.zone.ecs.core.Component

/**
 * The world boss species whose bane a master knows: it and its bestias hit those harder. Kept up by the slice that
 * knows what a master learned, see `worldboss`, so a blow only reads this.
 */
data class KnownBanes(val species: Set<Long>) : Component
