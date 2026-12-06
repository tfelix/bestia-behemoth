package net.bestia.zone.pantheon

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.text.ReadableSMSG
import net.bestia.zone.text.TextRef
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.settlement.TownCovering
import org.springframework.stereotype.Component

/** The temple's offering bowl points to the priest, who takes the offerings: see [OfferingTopicProvider]. */
@Component
class OfferingBowlInteraction(
  private val towns: TownCovering,
  private val patrons: TownPatrons,
  private val texts: PatronTexts,
  private val out: OutMessageProcessor,
) : PropInteraction {

  override val kind = StaticEntityKind.OFFERING_BOWL

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    val pose = world.get(propId, PropPose::class) ?: return null
    val account = world.get(actorId, Account::class)?.accountId ?: return null
    val patron = towns.settlementAt(pose.position)?.let(patrons::of) ?: return null

    out.sendToPlayer(account, ReadableSMSG(propId, TextRef(HINT_KEY, texts.slotsOf(patron))))

    return null
  }

  private companion object {
    const val HINT_KEY = "READABLE_OFFERING_BOWL"
  }
}
