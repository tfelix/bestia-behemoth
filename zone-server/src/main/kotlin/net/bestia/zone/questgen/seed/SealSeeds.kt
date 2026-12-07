package net.bestia.zone.questgen.seed

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import org.springframework.stereotype.Component

/** A world boss whose seal cracks now: whoever learns how it was bound can help hold it. Each master goes alone. */
@Component
class SealSeeds(private val seals: CrackingSealWatch) : QuestSeedSource {

  override fun seeds(): List<QuestSeed> {
    return seals.crackingNow().keys.sorted().map { monster ->
      QuestSeed(QuestSeed.Kind.SEAL_CRACKING, Actor(ActorType.MONSTER, monster), uniqueness = QuestSeed.Uniqueness.PERSONAL)
    }
  }
}
