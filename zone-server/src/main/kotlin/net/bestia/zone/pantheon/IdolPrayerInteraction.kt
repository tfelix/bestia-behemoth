package net.bestia.zone.pantheon

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Domain
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.observe.DeedFact
import net.bestia.zone.entity.observe.DeedObserver
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.pantheon.PatronBlessings.Outcome
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.text.ReadableSMSG
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.settlement.TownCovering
import org.springframework.stereotype.Component

/**
 * A master prays at a god's idol. In a town's temple the town's god answers, as its priest would; an idol at a
 * sanctuary or raised again in a ruin blesses in the name of the god it shows.
 */
@Component
class IdolPrayerInteraction(
  private val towns: TownCovering,
  private val patrons: TownPatrons,
  private val blessings: PatronBlessings,
  private val masters: MasterEntityResolver,
  private val out: OutMessageProcessor,
  private val furnishings: TempleFurnishings,
  private val deedObservers: List<DeedObserver>,
) : PropInteraction {

  override val kind = StaticEntityKind.TEMPLE_IDOL

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    val pose = world.get(propId, PropPose::class) ?: return null
    // An idol wears its god's domain as its model variant.
    val domain = world.get(propId, StaticVisual::class)?.variant?.let(Domain.entries::getOrNull) ?: return null
    val account = world.get(actorId, Account::class)?.accountId ?: return null
    val master = masters.masterEntityOf(world, actorId) ?: return null

    val town = towns.settlementAt(pose.position)?.takeIf { patrons.of(it) != null }
    val outcome = if (town != null) blessings.bless(world, master, town) else blessings.blessAtIdol(world, master, keyOf(pose.position), domain)
    val key = when (outcome) {
      Outcome.BLESSED, Outcome.BLESSED_FOR_FEAST -> BLESSED_KEY
      Outcome.ALREADY_TODAY -> ALREADY_KEY
      Outcome.IN_FAVOUR -> IN_FAVOUR_KEY
      Outcome.NO_GOD -> return null
    }
    // A prayer is a step of some quests: the blessing a house's heir asks for, the sign a hidden cult left.
    val prayedAt = if (town != null) WorldTarget.idol(town) else furnishings.cultOfSanctuaryAt(pose.position)?.let(WorldTarget::sanctuary)
    prayedAt?.let { target -> deedObservers.forEach { it.onDeed(world, DeedFact(actorId, DeedFact.Deed.EXAMINED, target)) } }
    out.sendToPlayer(account, ReadableSMSG(propId, TextRef(key, mapOf(SLOT_DOMAIN to TextArg.Token(PatronTexts.DOMAIN_PREFIX + domain.name)))))

    return null
  }

  private fun keyOf(at: Vec3L): Long {
    return (at.x shl 32) or (at.y and 0xFFFF_FFFFL)
  }

  private companion object {
    const val BLESSED_KEY = "READABLE_IDOL_BLESSED"
    const val ALREADY_KEY = "READABLE_IDOL_ALREADY"
    const val IN_FAVOUR_KEY = "READABLE_IDOL_IN_FAVOUR"

    const val SLOT_DOMAIN = "domain"
  }
}
