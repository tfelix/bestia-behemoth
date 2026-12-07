package net.bestia.zone.pantheon

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Domain
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.text.ReadableSMSG
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** A ruined town's fallen idol tells whose god it was. */
@Component
class FallenIdolInteraction(
  private val out: OutMessageProcessor,
) : PropInteraction {

  override val kind = StaticEntityKind.FALLEN_IDOL

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    // An idol wears its god's domain as its model variant.
    val domain = world.get(propId, StaticVisual::class)?.variant?.let(Domain.entries::getOrNull) ?: return null
    val account = world.get(actorId, Account::class)?.accountId ?: return null
    val slots = mapOf(SLOT_DOMAIN to TextArg.Token(PatronTexts.DOMAIN_PREFIX + domain.name))
    out.sendToPlayer(account, ReadableSMSG(propId, TextRef(HINT_KEY, slots)))

    return null
  }

  private companion object {
    const val HINT_KEY = "READABLE_FALLEN_IDOL"
    const val SLOT_DOMAIN = "domain"
  }
}
