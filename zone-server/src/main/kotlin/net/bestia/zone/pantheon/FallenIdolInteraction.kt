package net.bestia.zone.pantheon

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Domain
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.text.ReadableSMSG
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * A master at a ruined town's fallen idol lays down what they carry towards raising it, while a town asks for it,
 * and hears what is still missing. Otherwise the idol only tells whose god it was.
 */
@Component
class FallenIdolInteraction(
  private val deliveries: IdolDeliveries,
  private val masters: MasterEntityResolver,
  private val jobs: AsyncJobExecutor,
  private val out: OutMessageProcessor,
) : PropInteraction {

  override val kind = StaticEntityKind.FALLEN_IDOL

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    val at = world.get(propId, PropPose::class)?.position ?: return null
    // An idol wears its god's domain as its model variant.
    val domain = world.get(propId, StaticVisual::class)?.variant?.let(Domain.entries::getOrNull) ?: return null
    val account = world.get(actorId, Account::class)?.accountId ?: return null
    val master = masters.masterEntityOf(world, actorId) ?: return null
    val masterId = world.get(master, Master::class)?.masterId ?: return null

    jobs.submit(masterId) {
      val laid = deliveries.layDown(masterId, master, at)
      out.sendToPlayer(account, ReadableSMSG(propId, textOf(laid, domain)))
    }

    return null
  }

  private fun textOf(laid: IdolDeliveries.Laid?, domain: Domain): TextRef {
    val slots = mutableMapOf<String, TextArg>(SLOT_DOMAIN to TextArg.Token(PatronTexts.DOMAIN_PREFIX + domain.name))
    val key = when {
      laid == null -> HINT_KEY
      laid.raised -> RAISED_KEY
      laid.given > 0 -> GIVEN_KEY
      else -> MISSING_KEY
    }
    laid?.missing?.getOrNull(STONE)?.let { (itemId, units) -> slots += mapOf("stone" to TextArg.Number(units.toLong()), "stone_item" to TextArg.Item(itemId)) }
    laid?.missing?.getOrNull(GOODS)?.let { (itemId, units) -> slots += mapOf("goods" to TextArg.Number(units.toLong()), "goods_item" to TextArg.Item(itemId)) }

    return TextRef(key, slots)
  }

  private companion object {
    const val HINT_KEY = "READABLE_FALLEN_IDOL"
    const val GIVEN_KEY = "READABLE_FALLEN_IDOL_GIVEN"
    const val MISSING_KEY = "READABLE_FALLEN_IDOL_MISSING"
    const val RAISED_KEY = "READABLE_FALLEN_IDOL_RAISED"
    const val SLOT_DOMAIN = "domain"

    /** The order of an idol's materials, as its request asks for them. */
    const val STONE = 0
    const val GOODS = 1
  }
}
