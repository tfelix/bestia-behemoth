package net.bestia.zone.blackboard

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.place.ecs.Place
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.quest.QuestWorker
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * A click on a blackboard: a plain one opens its window, one with an action in its bag posts or withdraws a quest.
 * The reach is checked here on the tick; the rest is database work, handed to the clicking master's job queue.
 */
@Component
class BlackboardInteraction(
  private val boards: BlackboardService,
  private val jobs: AsyncJobExecutor,
  private val towns: BoardTowns,
  private val masters: MasterEntityResolver,
  private val names: BoardVisitNames,
) : PropInteraction {

  override val kind = StaticEntityKind.BLACKBOARD
  override val checksReachItself = true

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    return interact(world, actorId, propId, ScriptArgs.EMPTY)
  }

  override fun interact(world: World, actorId: EntityId, propId: EntityId, args: ScriptArgs): OpError? {
    if (!isInReach(world, actorId, propId)) {
      return OpError.TALK_OUT_OF_RANGE
    }
    val request = BlackboardRequest.parse(args)
    if (request == null) {
      LOG.warn { "Entity $actorId sent a blackboard request no client builds: $args" }
      return OpError.REQUEST_REFUSED
    }
    val visit = visitOf(world, actorId, propId) ?: return null

    jobs.submit(visit.masterId) { boards.handle(names.filledIn(visit), request) }

    return null
  }

  /**
   * A bestia at the board works for its master in its own name: it signs, carries and earns, and its master answers
   * for it. Their names are filled in off the tick.
   */
  private fun visitOf(world: World, actorId: EntityId, boardId: EntityId): BoardVisit? {
    val accountId = world.get(actorId, Account::class)?.accountId ?: return null
    val placeName = world.get(actorId, Place::class)?.place?.name ?: ""
    val boardAt = world.get(boardId, Position::class)?.toVec3L()
    val settlement = boardAt?.let(towns::settlementAt)

    val bestia = world.get(actorId, OwnedBestia::class)
    if (bestia != null) {
      val masterEntityId = masters.playedMasterEntityOf(bestia.masterId) ?: BoardVisit.NOT_IN_WORLD
      return BoardVisit(
        accountId, bestia.masterId, masterEntityId, masterName = "", boardId, placeName, boardAt, settlement,
        worker = QuestWorker(bestia.playerBestiaId, name = ""), actorEntityId = actorId,
      )
    }
    val master = world.get(actorId, Master::class) ?: return null

    return BoardVisit(accountId, master.masterId, actorId, master.name, boardId, placeName, boardAt, settlement)
  }

  private fun isInReach(world: World, actorId: EntityId, boardId: EntityId): Boolean {
    val actorAt = world.get(actorId, Position::class)?.toVec3L() ?: return false
    val boardAt = world.get(boardId, Position::class)?.toVec3L() ?: return false

    return actorAt.distance(boardAt) <= PlayerStructureService.RANGE_TILES
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
