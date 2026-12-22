package net.bestia.zone.townworks

import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.economy.WorldReserve
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.time.Clock

/**
 * A master giving coin to a town work at the town sign. The coin goes to that town's treasury, so it leaves the
 * players but stays on the NPC side. Tick thread only: the coin comes off the live bag first.
 */
@Component
class TownWorkDonations(
  private val works: TownWorks,
  private val catalogue: TownWorkCatalogue,
  private val coins: CoinPayments,
  private val economy: SettlementEconomyService,
  private val reserve: WorldReserve,
  private val honor: HonorService,
  private val config: EconomyConfig,
  private val clock: Clock = Clock.systemUTC(),
  private val gameLog: GameLog = GameLog.SILENT,
) {

  /**
   * Gives up to [wanted] coins, never more than the work still needs.
   *
   * @return false when nothing was given: the town does not list the work, it is built, the gift is too small or
   * the bag is short. An honest client offers none of these.
   */
  fun donate(world: World, actorId: EntityId, settlement: Int, work: TownWork, wanted: Long): Boolean {
    val master = world.get(actorId, Master::class) ?: return false
    if (work !in catalogue.offeredIn(settlement) || works.isBuilt(settlement, work)) return false

    val goal = catalogue.goalOf(work)
    val missing = goal - works.donatedTo(settlement, work)
    val given = minOf(wanted, missing)
    // The last coins a work needs may be fewer than the smallest donation.
    if (given <= 0 || given < minOf(config.townWorks.minDonation, missing)) return false

    val paid = coins.payTo(world, actorId, master.masterId, given, CoinSource.DONATION) { intoTreasury(settlement, given) }
    if (!paid) return false

    val givenBefore = works.givenBy(settlement, work, master.masterId)
    val isFinished = works.record(settlement, work, master.masterId, master.name, given, goal, clock.instant())
    rewardHonor(world, actorId, settlement, givenBefore, givenBefore + given)
    log(master.masterId, settlement, work, given, isFinished)

    return true
  }

  private fun log(masterId: Long, settlement: Int, work: TownWork, given: Long, isFinished: Boolean) {
    gameLog.record(
      GameEvent(GameEventKind.TOWN_DONATION, masterId, subject = "$settlement", amount = given, detail = work.name)
    )
    val town = if (isFinished) catalogue.playerTownNameOf(settlement) else null
    if (town != null) {
      gameLog.record(GameEvent(GameEventKind.TOWN_GREW, masterId, subject = work.name, detail = town))
    }
  }

  private fun intoTreasury(settlement: Int, given: Long) {
    if (!economy.receive(settlement, given)) {
      reserve.charge(-given.toDouble(), CoinSource.DONATION)
    }
  }

  /** One act per full `coins-per-honor` given to the work in total, so many small gifts earn what one big one does. */
  private fun rewardHonor(world: World, actorId: EntityId, settlement: Int, givenBefore: Long, givenAfter: Long) {
    val terms = config.townWorks
    fun actsFor(given: Long): Long {
      return (given / terms.coinsPerHonor).coerceAtMost(terms.maxHonorPerWork.toLong())
    }

    repeat((actsFor(givenAfter) - actsFor(givenBefore)).toInt()) {
      honor.recordWith(world, HonorAct.DONATE_TO_TOWN, actorId, settlement)
    }
  }
}
