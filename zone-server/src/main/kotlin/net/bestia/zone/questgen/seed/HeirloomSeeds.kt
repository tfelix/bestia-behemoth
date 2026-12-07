package net.bestia.zone.questgen.seed

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.heirloom.Heirlooms
import org.springframework.stereotype.Component

/** Every family that lost one of its own on a field nearby and wants back what he carried. Each master goes alone. */
@Component
class HeirloomSeeds(
  private val world: WorldView,
  private val heirlooms: Heirlooms,
) : QuestSeedSource {

  override fun seeds(): List<QuestSeed> {
    // The families are worked out from the settlement sites, which are built on the tick.
    return world.read { heirlooms.all().toList() }.map { heirloom ->
      QuestSeed(
        QuestSeed.Kind.HEIRLOOM,
        Actor(ActorType.SETTLEMENT, heirloom.settlement),
        others = listOf(Actor(ActorType.SITE, heirloom.site)),
        uniqueness = QuestSeed.Uniqueness.PERSONAL,
        fallen = QuestSeed.Fallen(heirloom.site, heirloom.order),
      )
    }
  }
}
