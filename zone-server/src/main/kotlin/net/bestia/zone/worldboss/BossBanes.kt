package net.bestia.zone.worldboss

import net.bestia.zone.fact.FactRef

/** What a world boss is weak against. A master who knows it hits that boss harder, see [KnownBanesSystem]. */
object BossBanes {

  fun baneOf(monster: Int): FactRef = FactRef(FactRef.Subject.MONSTER, monster.toLong(), FactRef.Aspect.BANE)
}
