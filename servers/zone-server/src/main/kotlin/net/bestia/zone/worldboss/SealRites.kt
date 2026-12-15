package net.bestia.zone.worldboss

import net.bestia.zone.fact.FactRef

/**
 * The rite a world boss was bound with: who sealed it and by which god. A master who knows it holds a cracking
 * seal far longer, see `worldevent/seal`.
 */
object SealRites {

  fun riteOf(monster: Int): FactRef = FactRef(FactRef.Subject.MONSTER, monster.toLong(), FactRef.Aspect.TALE)
}
