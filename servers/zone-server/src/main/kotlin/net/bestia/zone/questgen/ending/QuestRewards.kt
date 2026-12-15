package net.bestia.zone.questgen.ending

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.plan.QuestPlan
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.heirloom.Heirlooms
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import net.bestia.zone.util.EntityId
import net.bestia.zone.workexp.ExpPayout
import net.bestia.zone.workexp.FightingTimeExp
import org.springframework.stereotype.Component

/**
 * What finishing a quest of the world is worth. Paid on the tick to the master who finished it, who is being
 * played: the last step was their own deed a moment ago.
 */
@Component
class QuestRewards(
  private val world: WorldView,
  private val sessions: ConnectionInfoService,
  private val honor: HonorService,
  private val economy: SettlementEconomyService,
  private val commodityItems: CommodityItems,
  private val config: QuestgenConfig,
  private val payout: ExpPayout,
  private val gear: QuestGear,
  private val heirlooms: Heirlooms,
  private val masters: MasterEntityResolver = MasterEntityResolver(sessions),
  private val fightingTime: FightingTimeExp = FightingTimeExp(),
) {

  enum class Ending {
    /** The master keeps what the quest was about. The thing itself is the reward. */
    KEEP,

    /** The master brought it to the town that wants it. */
    RETURN;

    companion object {

      /** A quest that ended with its bring step was a return. Any other last step leaves the thing with the master. */
      fun of(plan: QuestPlan, lastStage: Int): Ending {
        return if (plan.bringStep?.value?.objective?.stage == lastStage) RETURN else KEEP
      }
    }
  }

  fun pay(masterId: Long, plan: QuestPlan, ending: Ending) {
    val masterEntityId = playedEntityOf(masterId)
    if (masterEntityId == null) {
      LOG.warn { "Master $masterId finished the quest of ${plan.seed.subject} but is not played, so nothing is paid" }
      return
    }

    world.post { payOnTick(this, masterEntityId, masterId, plan, ending) }
  }

  /** A town pays for its artifact whoever brings it home, by the same rule as the end of its quest. */
  fun payReturn(masterId: Long, home: Int) {
    val masterEntityId = playedEntityOf(masterId)
    if (masterEntityId == null) {
      LOG.warn { "Master $masterId brought an artifact home to $home but is not played, so nothing is paid" }
      return
    }

    world.post { payTheTown(this, masterEntityId, masterId, home) }
  }

  /**
   * A temple pays each master as they hand in, by their share: the whole request is worth one quest's experience,
   * and so many units given in all are worth a point of honor in the town that asks. On the tick.
   */
  fun payTempleShare(world: World, masterEntityId: EntityId, masterId: Long, plan: QuestPlan, share: TempleShare) {
    val name = world.get(masterEntityId, Master::class)?.name ?: return
    val exp = (expFor(plan).toLong() * share.given / share.required).toInt().coerceAtLeast(1)
    payout.pay(world, masterEntityId, masterEntityId, exp)

    val perHonor = config.templeUnitsPerHonor
    val honorEarned = (share.givenBefore + share.given) / perHonor - share.givenBefore / perHonor
    if (honorEarned > 0) {
      plan.seed.askingTown?.let { honor.changeSettlement(masterId, name, it, honorEarned) }
    }
  }

  /** What one master handed in to a temple request just now, and before, of the [required] units in all. */
  data class TempleShare(val given: Int, val givenBefore: Int, val required: Int)

  fun expFor(plan: QuestPlan): Int {
    return fightingTime.expFor(plan.suggestedLevel, config.expFightingSeconds, config.expMaxLevelShare)
  }

  private fun payOnTick(world: World, masterEntityId: EntityId, masterId: Long, plan: QuestPlan, ending: Ending) {
    val name = world.get(masterEntityId, Master::class)?.name ?: return
    payout.pay(world, masterEntityId, masterEntityId, expFor(plan))

    if (plan.seed.kind == QuestSeed.Kind.NEWS) {
      honor.changeSettlement(masterId, name, plan.seed.subject.index, config.newsHonor)
    }
    plan.seed.fallen?.let { payTheFamily(world, masterEntityId, masterId, name, plan, it) }
    if (plan.seed.kind == QuestSeed.Kind.VENGEANCE) {
      honor.changeSettlement(masterId, name, TownsfolkIdentity.settlementOf(plan.startsAt.key.toLong()), config.oathHonor)
    }

    val home = plan.broughtTo ?: return
    when (ending) {
      Ending.KEEP -> honor.changeSettlement(masterId, name, home, -config.keepHonorLoss)
      Ending.RETURN -> payTheTown(world, masterEntityId, masterId, home)
    }
  }

  /** A family gives what it can: a piece of gear for the road the master took, finer from an old house. */
  private fun payTheFamily(world: World, masterEntityId: EntityId, masterId: Long, name: String, plan: QuestPlan, fallen: QuestSeed.Fallen) {
    honor.changeSettlement(masterId, name, plan.seed.subject.index, config.heirloomHonor)
    val oldHouse = heirlooms.at(WorldTarget.remains(fallen.site, fallen.order))?.house != null
    val gift = gear.at(plan.suggestedLevel, finer = oldHouse) ?: return

    val due = world.get(masterEntityId, CreateItemsIntent::class)?.grants.orEmpty()
    world.add(masterEntityId, CreateItemsIntent(due + gift))
  }

  private fun payTheTown(world: World, masterEntityId: EntityId, masterId: Long, home: Int) {
    val name = world.get(masterEntityId, Master::class)?.name ?: return
    honor.changeSettlement(masterId, name, home, config.returnHonor)
    payCoins(world, masterEntityId, economy.payReward(home, config.returnTreasuryShare, config.returnCoinsCap))
  }

  private fun playedEntityOf(masterId: Long): EntityId? {
    val accountId = sessions.activeMasters().entries.firstOrNull { it.value == masterId }?.key

    return accountId?.let(masters::selectedMasterEntityOf)
  }

  /** Added to whatever the master is already due this tick, because a second intent would replace the first. */
  private fun payCoins(world: World, masterEntityId: EntityId, coins: Long) {
    val coinId = commodityItems.coinItemId() ?: return
    if (coins <= 0) {
      return
    }

    val due = world.get(masterEntityId, CreateItemsIntent::class)?.grants.orEmpty()
    world.add(masterEntityId, CreateItemsIntent(due + CreateItemIntent(coinId, coins.toInt())))
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
