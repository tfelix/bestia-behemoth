package net.bestia.zone.ai.domain.bestia.action

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.bt.leaves.Wait
import net.bestia.zone.ai.bt.sequence
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.BtNode
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.GuildStorageDrops
import net.bestia.zone.ai.domain.bestia.JobChest
import net.bestia.zone.bestia.diary.BestiaHappened
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.travel.JourneyService

/**
 * Carries its load to a steward of its master's guild and hands in what the guild storage takes, grounding
 * [BestiaDomain.Goals.DELIVER] for a route that ends there. It takes nothing back: a carrier never takes from the
 * guild storage, so it eats what it carries.
 */
class DeliverToGuildActionTemplate(
  private val locomotion: Locomotion,
  private val journeys: JourneyService?,
  private val drops: GuildStorageDrops,
  private val work: DeliverActionTemplate.Work,
) : ActionTemplate {
  override val id = "deliverToGuild"

  override fun ground(state: WorldState): List<Action> {
    val position = state.get(BestiaDomain.POSITION) ?: return emptyList()
    val steward = state.get(BestiaDomain.TO_STEWARD) ?: return emptyList()
    val from = state.get(BestiaDomain.FROM_CHEST) ?: return emptyList()

    return listOf(
      Action(
        name = "deliverToGuild(${steward.entityId})",
        effects = listOf(Effects.set(BestiaDomain.CARGO_IN_BAG, false)),
        cost = { steward.position.distance(position).toFloat() + 1f },
        behavior = {
          sequence {
            +CarrierWork.goTo(steward.position, locomotion, journeys)
            +HandIn(from, steward, drops, work)
            +Wait(LoadUpActionTemplate.EXCHANGE_SECONDS)
          }
        },
      )
    )
  }

  /** Once only: the sequence ticks it again during the pause. */
  private class HandIn(
    private val from: JobChest,
    private val steward: GuildStorageDrops.Steward,
    private val drops: GuildStorageDrops,
    private val work: DeliverActionTemplate.Work,
  ) : BtNode {
    private var handedIn = false

    override fun tick(context: BtContext): Status {
      if (handedIn) return Status.SUCCESS

      val route = context.memory.get(BestiaDomain.ROUTE) ?: return Status.FAILURE
      val bag = context.world.get(context.entityId, Inventory::class) ?: return Status.FAILURE
      val cargo = work.care.cargoOf(bag, route.carry).filter { it.itemId != route.keepItemId }
      val delivered = drops.handIn(context.world, context.entityId, steward, cargo)
      if (delivered.isEmpty()) return Status.FAILURE

      work.labour.record(context.entityId, from.position.distance(steward.position) * work.labourSecondsPerTile)
      tellDelivered(context, delivered)

      handedIn = true
      return Status.SUCCESS
    }

    private fun tellDelivered(context: BtContext, delivered: Map<Long, Int>) {
      val owned = context.world.get(context.entityId, OwnedBestia::class) ?: return
      val items = delivered.mapNotNull { (itemId, amount) -> work.identifierOf(itemId)?.let { it to amount } }.toMap()
      if (items.isEmpty()) return

      work.news.tell(
        BestiaHappened(
          this, owned.masterId, owned.playerBestiaId, BestiaHappened.Kind.DELIVERED, items = items, place = GUILD_STORAGE,
        )
      )
    }

    override fun toString(): String = "HandIn(${steward.entityId})"
  }

  companion object {
    /** The place a delivery into the guild storage names, which the clients word themselves. */
    const val GUILD_STORAGE = "GUILD_STORAGE"
  }
}
