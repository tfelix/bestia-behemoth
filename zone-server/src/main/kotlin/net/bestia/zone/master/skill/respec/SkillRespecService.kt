package net.bestia.zone.master.skill.respec

import net.bestia.zone.ecs.core.World
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.master.skill.MasterSkillListBuilder
import net.bestia.zone.master.skill.MasterSkillTreeService
import net.bestia.zone.master.skill.SkillListSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/** A master pays coins to forget every point of its skill tree and gets the points back. Tick only. */
@Service
class SkillRespecService(
  private val skillTree: MasterSkillTreeService,
  private val coins: CoinPayments,
  private val config: RespecConfig,
  private val skillLists: MasterSkillListBuilder,
  private val out: OutMessageProcessor,
) {

  /** What a respec would give back and cost now. [respecs] is how many the master had before. */
  data class Quote(val points: Int, val price: Long, val respecs: Int)

  sealed interface Outcome {
    data class Done(val points: Int) : Outcome
    data class CannotAfford(val price: Long) : Outcome

    /** The price moved since [quote] was shown; it is the new one. */
    data class PriceChanged(val quote: Quote) : Outcome
    data object NothingToForget : Outcome
  }

  fun quote(world: World, masterEntityId: EntityId): Quote? {
    val known = world.get(masterEntityId, KnownSkills::class) ?: return null
    val respecs = world.get(masterEntityId, SkillRespecs::class) ?: return null
    val points = skillTree.investedLevels(known).values.sum()

    return Quote(points, config.priceAfter(respecs.count), respecs.count)
  }

  /**
   * [quotedRespecs] is the count the player was shown the price for. The price only moves with that count, so a
   * mismatch means the player has not seen what this would cost.
   */
  fun respec(world: World, accountId: AccountId, masterEntityId: EntityId, quotedRespecs: Int): Outcome? {
    val quote = quote(world, masterEntityId) ?: return null
    val masterId = world.get(masterEntityId, Master::class)?.masterId ?: return null

    return when {
      quote.points == 0 -> Outcome.NothingToForget
      quote.respecs != quotedRespecs -> Outcome.PriceChanged(quote)
      !coins.pay(world, masterEntityId, masterId, quote.price, CoinSource.RESPEC) -> Outcome.CannotAfford(quote.price)
      else -> forget(world, accountId, masterEntityId)
    }
  }

  private fun forget(world: World, accountId: AccountId, masterEntityId: EntityId): Outcome {
    // Raised before the forgetting is persisted, so the write-behind saves the count with the refunded points.
    world.get(masterEntityId, SkillRespecs::class)?.let { it.count += 1 }
    val points = skillTree.forgetAll(world, accountId, masterEntityId)

    // The skill list is not part of the dirty sync, see InvestSkillPointHandler.
    out.sendToPlayer(accountId, SkillListSMSG(masterEntityId, skillLists.entriesFor(world, masterEntityId)))

    return Outcome.Done(points)
  }
}
