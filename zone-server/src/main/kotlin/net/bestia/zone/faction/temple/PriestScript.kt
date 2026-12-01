package net.bestia.zone.faction.temple

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.DeedFact
import net.bestia.zone.entity.observe.DeedObserver
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.script.EntityScript
import net.bestia.zone.script.ScriptArgKeys
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Speaking to a temple's priest counts as talking to the temple for any quest, such as the Novitiate's pilgrimage.
 * A member of its Order gets the priest's window, and each of its buttons clicks the priest again with an action.
 */
@Component
class PriestScript(
  private val temples: TempleRegistry,
  private val sites: TempleSites,
  private val siege: TempleSiege,
  private val statusEffects: StatusEffectService,
  private val deedObservers: List<DeedObserver>,
  private val out: OutMessageProcessor,
) : EntityScript {

  override fun onInteract(world: World, actorId: EntityId, entityId: EntityId): OpError? {
    return onInteract(world, actorId, entityId, ScriptArgs.EMPTY)
  }

  override fun onInteract(world: World, actorId: EntityId, entityId: EntityId, args: ScriptArgs): OpError? {
    val priest = world.get(entityId, TempleNpc::class) ?: return null
    if (!isInTalkingRange(world, actorId, entityId)) {
      return OpError.TALK_OUT_OF_RANGE
    }
    deedObservers.forEach { it.onDeed(world, DeedFact(actorId, DeedFact.Deed.TALKED_TO, WorldTarget.temple(priest.siteStructureId))) }

    val temple = temples.of(priest.siteStructureId) ?: return null
    if (world.get(actorId, FactionMembership::class)?.faction != temple.faction) {
      return null
    }

    val refusal = when (args.text(ScriptArgKeys.ACTION)) {
      null -> null
      BLESS -> bless(world, actorId, temple.faction)
      FORTIFY -> fortify(world, actorId, temple)
      else -> OpError.REQUEST_REFUSED
    }
    sendWindow(world, actorId, entityId, temple)

    return refusal
  }

  /** A member who prays here is blessed for an hour. */
  private fun bless(world: World, memberId: EntityId, faction: Faction): OpError? {
    statusEffects.applyEffect(world, memberId, BLESSING_OF.getValue(faction), level = 1)

    return null
  }

  private fun fortify(world: World, memberId: EntityId, temple: Temple): OpError? {
    val templeId = sites.templeEntityOf(world, temple.siteStructureId) ?: return OpError.REQUEST_REFUSED

    return siege.fortify(world, memberId, templeId)
  }

  private fun sendWindow(world: World, memberId: EntityId, priestId: EntityId, temple: Temple) {
    val accountId = world.get(memberId, Account::class)?.accountId ?: return
    val fortified = temples.of(temple.siteStructureId)?.defense ?: temple.defense
    val coins = siege.nextStepCoins(temple.siteStructureId) ?: 0

    out.sendToPlayer(accountId, TemplePriestSMSG(priestId, fortified.level, fortified.steps, coins))
  }

  private fun isInTalkingRange(world: World, actorId: EntityId, priestId: EntityId): Boolean {
    val actorAt = world.get(actorId, Position::class)?.toVec3L() ?: return false
    val priestAt = world.get(priestId, Position::class)?.toVec3L() ?: return false

    return actorAt.distance(priestAt) <= TALK_RANGE
  }

  companion object {
    /** Mirror the client's priest window. */
    const val BLESS = "bless"
    const val FORTIFY = "fortify"

    private val BLESSING_OF = mapOf(
      Faction.CHAOS to StatusEffectId.CHAOS_BLESSING,
      Faction.ETERNITY to StatusEffectId.ETERNITY_BLESSING,
      Faction.CIRCLE to StatusEffectId.CIRCLE_BLESSING,
    )

    /** The range at which townsfolk talk, see `TalkService`. */
    private const val TALK_RANGE = 10L
  }
}
