package net.bestia.zone.companion.query

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.BusReply.Status
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.blackboard.BestiaEntities
import net.bestia.zone.blackboard.BlackboardRequest
import net.bestia.zone.blackboard.BlackboardService
import net.bestia.zone.blackboard.BoardTowns
import net.bestia.zone.blackboard.BoardVisit
import net.bestia.zone.blackboard.ecs.Blackboard
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.QuestOrigin
import net.bestia.zone.quest.QuestReward
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestView
import net.bestia.zone.quest.QuestWorker
import net.bestia.zone.text.TextArg
import org.springframework.stereotype.Service

/**
 * Blackboard commissions from the companion app, by the board's own rules. Without one of its bestias at a board, a
 * master posts and signs as if at the board of its home town. Writes run in the account's inbox, because the coins may
 * leave the bag of a master that is being played.
 */
@Service
class CommissionCommands(
  private val owned: OwnedMasters,
  private val boards: BlackboardService,
  private val quests: QuestService,
  private val offices: PostOffices,
  private val masters: MasterEntityResolver,
  private val itemTemplates: ItemTemplateRegistry,
  private val species: BestiaCatalogue,
  private val world: WorldView,
  private val inbox: AccountTaskExecutor,
  private val postings: BlackboardPostingRepository,
  private val bestias: BestiaEntities,
  private val towns: BoardTowns,
  private val plane: MapPlane,
) {

  fun list(correlationId: String, accountId: Long, query: ZoneQuery.Commissions): BusReply {
    owned.find(accountId, query.masterId) ?: return BusReply.of(correlationId, Status.NOT_FOUND)

    val seen = quests.boardFor(query.masterId, QuestOrigin.TOWN) + quests.boardFor(query.masterId, QuestOrigin.BLACKBOARD)
    val endedOwn = quests.logOf(query.masterId).filter { it.status.isEnded && it.origin == QuestOrigin.BLACKBOARD }
    val destinations = world.read { offices.standingOffices() }.associate { it.settlement to it.name }

    return BusReply.ok(
      correlationId, ZoneAnswer.Commissions((seen + endedOwn).map(::toAnswer), destinations, workersAtBoards(query.masterId)),
    )
  }

  fun post(correlationId: String, accountId: Long, query: ZoneQuery.PostCommission): BusReply {
    val request = requestOf(query) ?: return BusReply.of(correlationId, Status.INVALID, "No board form takes that commission")

    return inInbox(correlationId, accountId, query.masterId, query.playerBestiaId) { visit -> boards.act(visit, request) }
  }

  fun sign(correlationId: String, accountId: Long, query: ZoneQuery.SignCommission): BusReply {
    return inInbox(correlationId, accountId, query.masterId, query.playerBestiaId) { visit ->
      boards.act(visit, BlackboardRequest.Sign(query.questId))
    }
  }

  fun withdraw(correlationId: String, accountId: Long, query: ZoneQuery.WithdrawCommission): BusReply {
    return inInbox(correlationId, accountId, query.masterId, bestiaId = null) { visit -> boards.withdraw(visit.masterId, query.questId) }
  }

  fun abandon(correlationId: String, accountId: Long, query: ZoneQuery.AbandonCommission): BusReply {
    return inInbox(correlationId, accountId, query.masterId, bestiaId = null) { visit ->
      if (quests.abandon(visit.masterId, query.questId)) null else OpError.REQUEST_REFUSED
    }
  }

  private fun inInbox(
    correlationId: String,
    accountId: Long,
    masterId: Long,
    bestiaId: Long?,
    act: (BoardVisit) -> OpError?,
  ): BusReply {
    var reply = BusReply.of(correlationId, Status.NOT_FOUND)
    inbox.onIo(accountId) {
      // Never let this throw: a failure in an account's inbox closes that account's game connection.
      reply = try {
        val master = owned.find(accountId, masterId) ?: return@onIo
        val visit = if (bestiaId == null) homeVisitOf(accountId, master) else bestiaVisitOf(accountId, master, bestiaId)
        val answer = if (visit == null) NOT_AT_A_BOARD else act(visit)?.name
        BusReply.ok(correlationId, ZoneAnswer.CommissionDone(answer))
      } catch (e: Exception) {
        LOG.error(e) { "Commission request of master $masterId of account $accountId failed" }
        BusReply.of(correlationId, Status.BUSY, "internal error")
      }
    }.join()

    return reply
  }

  /** The master at the board of its home town. Its live bag follows only while it is played. */
  private fun homeVisitOf(accountId: Long, master: Master): BoardVisit {
    val home = offices.homeOf(master.homePostOffice, master.homeSettlementName)
    val office = home?.let { world.read { offices.officeOf(it) } }

    return BoardVisit(
      accountId = accountId,
      masterId = master.id,
      masterEntityId = masters.playedMasterEntityOf(master.id) ?: NOT_IN_WORLD,
      masterName = master.name,
      boardEntityId = NOT_IN_WORLD,
      placeName = office?.name.orEmpty(),
      boardAt = home?.let { world.read { offices.doorOf(it) } },
      settlement = home,
    )
  }

  /** One of the master's bestias at the board it stands at, as if it had walked up and clicked it. */
  private fun bestiaVisitOf(accountId: Long, master: Master, bestiaId: Long): BoardVisit? {
    val bestia = bestias.liveEntityOf(bestiaId) ?: return null
    val at = boardNear(bestia, master.id, bestiaId) ?: return null
    val settlement = towns.settlementAt(at.position)

    return BoardVisit(
      accountId = accountId,
      masterId = master.id,
      masterEntityId = masters.playedMasterEntityOf(master.id) ?: BoardVisit.NOT_IN_WORLD,
      masterName = master.name,
      boardEntityId = at.boardEntityId,
      placeName = settlement?.let { world.read { offices.officeOf(it)?.name } }.orEmpty(),
      boardAt = at.position,
      settlement = settlement,
      worker = QuestWorker(bestiaId, bestias.nameOf(bestiaId)),
      actorEntityId = bestia,
    )
  }

  private data class BoardAt(val boardEntityId: Long, val position: Vec3L)

  /** The board within reach of the master's bestia [entityId], if it stands at one. */
  private fun boardNear(entityId: Long, masterId: Long, bestiaId: Long): BoardAt? {
    return world.read {
      get(entityId, OwnedBestia::class)?.takeIf { it.masterId == masterId && it.playerBestiaId == bestiaId } ?: return@read null
      val at = get(entityId, Position::class)?.toVec3L() ?: return@read null
      var nearest: BoardAt? = null
      query(Blackboard::class, Position::class).each { id ->
        val boardAt = get<Position>().toVec3L()
        if (boardAt.distance(at) <= BOARD_REACH && (nearest == null || boardAt.distance(at) < nearest!!.position.distance(at))) {
          nearest = BoardAt(id, boardAt)
        }
      }
      nearest
    }
  }

  /** The master's bestias that stand at a board now, and the town each is in. */
  private fun workersAtBoards(masterId: Long): List<ZoneAnswer.Commissions.Worker> {
    val atBoards = world.read {
      val found = ArrayList<Pair<Long, Vec3L>>()
      query(OwnedBestia::class, Position::class).each { id ->
        val owner = get<OwnedBestia>()
        if (owner.masterId != masterId) return@each
        val at = get<Position>().toVec3L()
        var near = false
        query(Blackboard::class, Position::class).each { _ -> if (get<Position>().toVec3L().distance(at) <= BOARD_REACH) near = true }
        if (near) found += owner.playerBestiaId to at
      }
      found
    }

    return atBoards.map { (bestiaId, at) ->
      val town = towns.settlementAt(at)?.let { world.read { offices.officeOf(it)?.name } }.orEmpty()
      ZoneAnswer.Commissions.Worker(bestiaId, bestias.nameOf(bestiaId), town)
    }
  }

  private fun requestOf(query: ZoneQuery.PostCommission): BlackboardRequest? {
    return when (query.kind) {
      "GATHER" -> query.itemId?.let { BlackboardRequest.Post(it, query.amount, query.coinsEach, query.days) }
      // Packed from the master's bag at the board of its home town, where a courier picks the crate up.
      "TRANSPORT" -> query.itemId?.let { item ->
        query.destination?.let { destination ->
          query.jobMinutes?.let { BlackboardRequest.PostTransport(item, query.amount, destination, query.reward, query.days, it) }
        }
      }
      "BOUNTY" -> query.speciesId?.let { BlackboardRequest.PostSpeciesBounty(it, query.amount, query.coinsEach, query.days) }
      "BOSS" -> query.lairFeatureId?.let { BlackboardRequest.PostLairBounty(it, query.reward, query.days, query.jobMinutes) }
      "OUTLAW" -> query.targetName?.let { BlackboardRequest.PostOutlawBounty(it, query.reward, query.days) }
      "BODYGUARD" -> query.destination?.let { destination ->
        query.jobMinutes?.let { BlackboardRequest.PostBodyguard(destination, query.reward, query.days, it) }
      }
      else -> null
    }
  }

  private fun toAnswer(view: QuestView): ZoneAnswer.Commissions.Commission {
    val objective = view.objectives.firstOrNull()
    val destination = postings.findByQuestId(view.questId)?.destinationSettlement
    val door = destination?.let { world.read { offices.doorOf(it) } }

    return ZoneAnswer.Commissions.Commission(
      questId = view.questId,
      kind = kindOf(objective?.kind),
      status = view.status.name,
      role = view.role.name,
      titleKey = view.title.key,
      titleArgs = view.title.args.mapValues { (_, arg) -> textOf(arg) },
      suggestedLevel = view.suggestedLevel,
      deadlineEpochMs = view.deadline.toEpochMilli(),
      posterName = view.posterName,
      coinsEach = view.rewardOf(QuestReward.Kind.COINS_PER_UNIT),
      coins = view.rewardOf(QuestReward.Kind.COINS),
      exp = view.rewardOf(QuestReward.Kind.EXP),
      assigned = view.assigned,
      taken = view.taken,
      stake = view.stake,
      jobMinutes = view.jobTime?.toMinutes()?.toInt() ?: 0,
      progress = objective?.progress ?: 0,
      required = objective?.required ?: 0,
      workerName = view.workerName,
      workerBestiaId = view.workerBestiaId,
      destinationName = destination?.let { world.read { offices.officeOf(it)?.name } },
      destinationEastMetres = door?.let(plane::eastMetres),
      destinationNorthMetres = door?.let(plane::northMetres),
    )
  }

  private fun kindOf(objective: ObjectiveKind?): String {
    return when (objective) {
      ObjectiveKind.CARRY -> "TRANSPORT"
      ObjectiveKind.ARRIVE -> "BODYGUARD"
      ObjectiveKind.KILL -> "BOUNTY"
      else -> "GATHER"
    }
  }

  private fun textOf(arg: TextArg): String {
    return when (arg) {
      is TextArg.Item -> "item:${itemTemplates.identifierOf(arg.itemId) ?: arg.itemId}"
      is TextArg.Species -> "species:${species.find(arg.speciesId)?.identifier ?: arg.speciesId}"
      is TextArg.Number -> arg.value.toString()
      is TextArg.Name -> arg.value
      is TextArg.Text -> arg.value
      else -> ""
    }
  }

  private fun QuestView.rewardOf(kind: QuestReward.Kind): Long {
    return rewards.firstOrNull { it.kind == kind }?.amount ?: 0
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    /** No entity: the master is not in the world, or there is no board. */
    const val NOT_IN_WORLD = -1L

    /** How close to a board a bestia must stand to work there from the phone, in metres: reasonably close. */
    const val BOARD_REACH = 30L

    /** The refusal when the bestia named is not standing at a board. */
    const val NOT_AT_A_BOARD = "BESTIA_NOT_AT_A_BOARD"
  }
}
