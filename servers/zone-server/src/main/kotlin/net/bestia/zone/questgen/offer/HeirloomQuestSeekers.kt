package net.bestia.zone.questgen.offer

import net.bestia.zone.ecs.core.World
import net.bestia.zone.fact.ecs.KnownFacts
import net.bestia.zone.heirloom.Heirloom
import net.bestia.zone.heirloom.HeirloomSeekers
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** A master looks for a family's heirloom from accepting its quest until they bring it home. On the tick. */
@Component
class HeirloomQuestSeekers(private val offers: QuestOffers) : HeirloomSeekers {

  override fun isSeeking(world: World, masterEntity: EntityId, heirloom: Heirloom): Boolean {
    val masterId = world.get(masterEntity, Master::class)?.masterId ?: return false
    val offer = offers.heirloomAt(heirloom.remains) ?: return false
    val broughtHome = world.get(masterEntity, KnownFacts::class)?.knows(QuestOffers.doneOf(offer.planId)) == true

    return offers.isHeldBy(offer.planId, masterId) && !broughtHome
  }
}
