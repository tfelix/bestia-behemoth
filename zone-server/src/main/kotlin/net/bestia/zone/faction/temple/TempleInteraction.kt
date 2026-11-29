package net.bestia.zone.faction.temple

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.script.ScriptArgKeys
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** A member clicks its Order's temple: it is offered the next fortification step, and confirming pays for it. */
@Component
class TempleInteraction(
  private val siege: TempleSiege,
  private val temples: TempleRegistry,
  private val out: OutMessageProcessor,
) : PropInteraction {

  override val kind = StaticEntityKind.TEMPLE

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    refusal(world, actorId, propId)?.let { return it }
    val marker = world.get(propId, StandingTemple::class) ?: return null
    val defense = temples.of(marker.siteStructureId)?.defense ?: return null
    val accountId = world.get(actorId, Account::class)?.accountId ?: return null

    val coins = siege.nextStepCoins(marker.siteStructureId) ?: 0
    out.sendToPlayer(accountId, TempleFortifyOfferSMSG(propId, defense.level, defense.steps, coins))
    return null
  }

  override fun interact(world: World, actorId: EntityId, propId: EntityId, args: ScriptArgs): OpError? {
    if (args.text(ScriptArgKeys.ACTION) != FORTIFY) {
      return interact(world, actorId, propId)
    }

    return refusal(world, actorId, propId) ?: siege.fortify(world, actorId, propId)
  }

  /** Rivals click a temple to attack it; only members, standing near it, may fortify it. */
  private fun refusal(world: World, actorId: EntityId, templeId: EntityId): OpError? {
    if (world.get(actorId, FactionMembership::class)?.faction != world.get(templeId, FactionOwned::class)?.faction) {
      return OpError.FACTION_NOT_SWORN
    }
    val actorAt = world.get(actorId, Position::class)?.toVec3L() ?: return OpError.REQUEST_REFUSED
    val templeAt = world.get(templeId, Position::class)?.toVec3L() ?: return OpError.REQUEST_REFUSED

    return if (actorAt.distance(templeAt) > REACH_TILES) OpError.BUILD_OUT_OF_RANGE else null
  }

  companion object {
    /** Mirrors the client's fortify dialog. */
    const val FORTIFY = "fortify"

    /** A temple is wide: the reach of a builder, from its footing. */
    private const val REACH_TILES = PlayerStructureService.RANGE_TILES + 3
  }
}
