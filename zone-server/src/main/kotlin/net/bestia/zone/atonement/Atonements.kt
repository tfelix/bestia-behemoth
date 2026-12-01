package net.bestia.zone.atonement

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.account.persistence.PlayerBestiaRepository
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.honor.HonorService
import net.bestia.zone.honor.ecs.Honor
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.master.bestia.PlayerBestiaLoss
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

/**
 * Atonement at a Shrine of Atonement: a master below the persecution threshold pays coins and gives up one of its
 * bestias for good, and the gods wipe its honor debt. The bestia comes from the world or from storage, never the
 * one the player drives.
 */
@Service
class Atonements(
  private val masters: MasterEntityResolver,
  private val honor: HonorService,
  private val coins: CoinPayments,
  private val loss: PlayerBestiaLoss,
  private val playerBestias: PlayerBestiaRepository,
  private val out: OutMessageProcessor,
  private val asyncJobs: AsyncJobExecutor,
  private val worldView: WorldView,
  private val transactions: TransactionTemplate,
) {

  /** Who stands at the shrine: the master, and the entity the player drives, which may be one of its bestias. */
  private class Pilgrim(val actorId: EntityId, val masterEntityId: EntityId, val masterId: Long, val accountId: Long)

  /** On the tick. Sends what atoning costs, with the bestias that are strong enough. */
  fun offer(world: World, actorId: EntityId, shrineId: EntityId): OpError? {
    val pilgrim = pilgrimOf(world, actorId) ?: return null
    refusal(world, pilgrim, shrineId)?.let { return it }

    val price = priceFor(world, pilgrim)
    val levelsInWorld = levelsInWorld(world, pilgrim)

    asyncJobs.submit(pilgrim.masterId) {
      val bestias = transactions.execute { fitBestias(pilgrim, price, levelsInWorld) }.orEmpty()
      out.sendToPlayer(pilgrim.accountId, AtonementOfferSMSG(shrineId, price.coins, price.bestiaLevel, bestias))
    }

    return null
  }

  /** On the tick. A bestia out in the world is given up at once; one in storage is checked off the tick first. */
  fun atone(world: World, actorId: EntityId, shrineId: EntityId, playerBestiaId: PlayerBestiaId): OpError? {
    val pilgrim = pilgrimOf(world, actorId) ?: return null
    refusal(world, pilgrim, shrineId)?.let { return it }

    val price = priceFor(world, pilgrim)
    if (coins.heldBy(world, pilgrim.masterEntityId) < price.coins) {
      return OpError.ATONEMENT_CANNOT_AFFORD
    }

    val inWorld = OwnedBestia.ownedBy(world, pilgrim.masterId).firstOrNull { it.playerBestiaId == playerBestiaId }
    if (inWorld == null) {
      atoneWithStored(pilgrim, playerBestiaId)
      return null
    }

    val bestiaId = inWorld.entityId
    val level = world.get(bestiaId, Level::class)?.level ?: 0
    if (bestiaId == pilgrim.actorId || level < price.bestiaLevel) {
      return OpError.ATONEMENT_BESTIA_UNFIT
    }

    return complete(world, pilgrim, price) { loss.lose(world, bestiaId) }
  }

  private fun atoneWithStored(pilgrim: Pilgrim, playerBestiaId: PlayerBestiaId) {
    asyncJobs.submit(pilgrim.masterId) {
      val level = transactions.execute {
        playerBestias.findByIdOrNull(playerBestiaId)?.takeIf { it.master.id == pilgrim.masterId && it.isStored }?.level
      }

      // Back on the tick, honor and purse may have moved meanwhile, so the price is asked again.
      val refusal = worldView.modify(pilgrim.masterEntityId) { _ ->
        val now = priceFor(this, pilgrim)
        if (level == null || level < now.bestiaLevel) {
          OpError.ATONEMENT_BESTIA_UNFIT
        } else {
          complete(this, pilgrim, now) { asyncJobs.submit(pilgrim.masterId) { loss.loseStored(playerBestiaId) } }
        }
      }
      refusal?.let { out.sendToPlayer(pilgrim.accountId, OperationErrorSMSG(it)) }
    }
  }

  /** Pays, takes the bestia through [sacrifice] and wipes the debt; or refuses with nothing taken. */
  private fun complete(world: World, pilgrim: Pilgrim, price: AtonementPrice, sacrifice: () -> Unit): OpError? {
    if (!AtonementPrice.mayAtone(globalOf(world, pilgrim))) {
      return OpError.ATONEMENT_HONOR_TOO_HIGH
    }
    if (!coins.pay(world, pilgrim.masterEntityId, pilgrim.masterId, price.coins, CoinSource.ATONEMENT)) {
      return OpError.ATONEMENT_CANNOT_AFFORD
    }

    sacrifice()
    honor.atone(world, pilgrim.masterEntityId)
    return null
  }

  private fun refusal(world: World, pilgrim: Pilgrim, shrineId: EntityId): OpError? {
    val actorAt = world.get(pilgrim.actorId, Position::class)?.toVec3L() ?: return OpError.REQUEST_REFUSED
    val shrineAt = world.get(shrineId, Position::class)?.toVec3L() ?: return OpError.REQUEST_REFUSED
    if (actorAt.distance(shrineAt) > REACH) {
      return OpError.TALK_OUT_OF_RANGE
    }

    return if (AtonementPrice.mayAtone(globalOf(world, pilgrim))) null else OpError.ATONEMENT_HONOR_TOO_HIGH
  }

  private fun pilgrimOf(world: World, actorId: EntityId): Pilgrim? {
    val masterEntityId = masters.masterEntityOf(world, actorId) ?: return null
    val masterId = world.get(masterEntityId, Master::class)?.masterId ?: return null
    val accountId = world.get(masterEntityId, Account::class)?.accountId ?: return null

    return Pilgrim(actorId, masterEntityId, masterId, accountId)
  }

  private fun priceFor(world: World, pilgrim: Pilgrim): AtonementPrice {
    val earlier = world.get(pilgrim.masterEntityId, Honor::class)?.atonements ?: 0
    return AtonementPrice.of(globalOf(world, pilgrim), earlier)
  }

  private fun globalOf(world: World, pilgrim: Pilgrim): Int {
    return honor.combined(world, pilgrim.masterEntityId, settlement = null)
  }

  /** Each of the master's bestias out in the world, by its player bestia id, at its live level. Not the driven one. */
  private fun levelsInWorld(world: World, pilgrim: Pilgrim): Map<PlayerBestiaId, Int> {
    return OwnedBestia.ownedBy(world, pilgrim.masterId)
      .filter { it.entityId != pilgrim.actorId }
      .associate { it.playerBestiaId to (world.get(it.entityId, Level::class)?.level ?: 0) }
  }

  /** In a transaction. The stored bestias, and those out in the world, strong enough to be given up. */
  private fun fitBestias(
    pilgrim: Pilgrim,
    price: AtonementPrice,
    levelsInWorld: Map<PlayerBestiaId, Int>,
  ): List<AtonementOfferSMSG.Bestia> {
    return playerBestias.findAllByMasterId(pilgrim.masterId).mapNotNull { row ->
      val level = when {
        row.isStored -> row.level
        else -> levelsInWorld[row.id] ?: return@mapNotNull null
      }
      if (level < price.bestiaLevel) return@mapNotNull null

      AtonementOfferSMSG.Bestia(row.id, row.bestia.id, row.name.orEmpty(), level, row.isStored)
    }
  }

  private companion object {
    /** The range at which townsfolk talk, see `TalkService`. */
    const val REACH = 10L
  }
}
