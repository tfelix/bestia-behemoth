package net.bestia.zone.townworks.sign

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.cartography.SettlementNames
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.townworks.TownWorkCatalogue
import net.bestia.zone.townworks.TownWorkDonations
import net.bestia.zone.townworks.TownWorks
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** A click on a town sign: a plain one opens the town's works, one with `donate` in its bag gives to one first. */
@Component
class TownSignInteraction(
  private val donations: TownWorkDonations,
  private val works: TownWorks,
  private val catalogue: TownWorkCatalogue,
  private val names: SettlementNames,
  private val out: OutMessageProcessor,
  private val config: EconomyConfig,
) : PropInteraction {

  override val kind = StaticEntityKind.TOWN_SIGN
  override val checksReachItself = true

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    return interact(world, actorId, propId, ScriptArgs.EMPTY)
  }

  override fun interact(world: World, actorId: EntityId, propId: EntityId, args: ScriptArgs): OpError? {
    val settlement = world.get(propId, TownSign::class)?.settlement ?: return null
    if (!isInReach(world, actorId, propId)) {
      return OpError.TALK_OUT_OF_RANGE
    }
    val request = TownSignRequest.parse(args) ?: return refuseForged(actorId, args)

    return serve(world, actorId, propId, settlement, names.nameOf(settlement) ?: "", request)
  }

  /** Gives first when [request] asks it, then shows the works of [settlement]. Also serves a player town's sign. */
  fun serve(
    world: World, actorId: EntityId, signId: EntityId, settlement: Int, townName: String, request: TownSignRequest,
  ): OpError? {
    if (request is TownSignRequest.Donate && !donations.donate(world, actorId, settlement, request.work, request.coins)) {
      // Somebody else may have finished the work a moment before; the window below shows it.
      LOG.debug { "Entity $actorId could not give ${request.coins} to ${request.work} in town $settlement" }
    }

    val accountId = world.get(actorId, Account::class)?.accountId ?: return null
    out.sendToPlayer(accountId, windowFor(world, actorId, signId, settlement, townName))

    return null
  }

  fun refuseForged(actorId: EntityId, args: ScriptArgs): OpError {
    LOG.warn { "Entity $actorId sent a town sign request no client builds: $args" }
    return OpError.REQUEST_REFUSED
  }

  private fun windowFor(world: World, actorId: EntityId, signId: EntityId, settlement: Int, townName: String): TownWorksSMSG {
    val terms = config.townWorks
    val masterId = world.get(actorId, Master::class)?.masterId
    val entries = catalogue.offeredIn(settlement).map { work ->
      TownWorksSMSG.Entry(
        work = work,
        goal = catalogue.goalOf(work),
        donated = works.donatedTo(settlement, work),
        built = works.isBuilt(settlement, work),
        yours = masterId?.let { works.givenBy(settlement, work, it) } ?: 0,
        terms = catalogue.termsOf(work),
        plaque = works.topDonors(settlement, work, terms.plaqueNames),
      )
    }

    return TownWorksSMSG(
      signEntityId = signId,
      townName = townName,
      works = entries,
      minDonation = terms.minDonation,
      coinsPerHonor = terms.coinsPerHonor,
      maxHonorPerWork = terms.maxHonorPerWork,
    )
  }

  fun isInReach(world: World, actorId: EntityId, signId: EntityId): Boolean {
    val actorAt = world.get(actorId, Position::class)?.toVec3L() ?: return false
    val signAt = world.get(signId, Position::class)?.toVec3L() ?: return false

    return actorAt.distance(signAt) <= PlayerStructureService.RANGE_TILES
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
