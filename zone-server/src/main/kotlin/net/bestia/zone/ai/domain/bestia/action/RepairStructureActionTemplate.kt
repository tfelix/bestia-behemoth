package net.bestia.zone.ai.domain.bestia.action

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.bt.leaves.MoveTo
import net.bestia.zone.ai.bt.sequence
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.BtNode
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.JobChest
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.item.container.ItemHandover
import net.bestia.zone.ai.domain.bestia.OpenRepair
import net.bestia.zone.ai.domain.bestia.StructureRepairs
import net.bestia.zone.prop.PlayerStructureService

/**
 * Walks to a damaged building of its master's and repairs it until it is whole or the materials it paid in run out,
 * grounding [BestiaDomain.Goals.BUILD] once no site is left. What its bag lacks for the repair it fetches from its
 * chest first.
 */
class RepairStructureActionTemplate(
  private val locomotion: Locomotion,
  private val repairs: StructureRepairs,
  private val handover: ItemHandover,
  private val aoi: EntityAOIService,
) : ActionTemplate {
  override val id = "repairStructure"

  override fun ground(state: WorldState): List<Action> {
    val position = state.get(BestiaDomain.POSITION) ?: return emptyList()
    val chest = state.get(BestiaDomain.JOB_CHEST)

    return state.get(BestiaDomain.OPEN_REPAIRS).orEmpty().map { repair ->
      val restock = chest?.takeIf { repair.needs.isNotEmpty() }
      val detour = restock?.let { it.position.distance(position) + it.position.distance(repair.position) }
      Action(
        name = "repairStructure(${repair.structureId})",
        effects = listOf(Effects.set(BestiaDomain.BUILT, true)),
        cost = { (detour ?: repair.position.distance(position)).toFloat() + 1f },
        behavior = {
          sequence {
            if (restock != null) +Restock(restock, repair.needs, locomotion, handover, aoi)
            +MoveTo(repair.position, locomotion, arrivalRadius = REACH)
            +Repair(repair, repairs)
          }
        },
      )
    }
  }

  /**
   * Walks to the chest and takes what it has of what the repair needs; with none, the repair fails and is given up.
   * Done once: the sequence ticks it again on the way to the building, which is far from the chest.
   */
  private class Restock(
    private val chest: JobChest,
    private val needs: Map<Long, Int>,
    locomotion: Locomotion,
    private val handover: ItemHandover,
    private val aoi: EntityAOIService,
  ) : BtNode {
    private val walk = MoveTo(chest.position, locomotion, arrivalRadius = ChestExchange.REACH)
    private var taken = false

    override fun tick(context: BtContext): Status {
      if (taken) return Status.SUCCESS
      walk.tick(context).takeIf { it != Status.SUCCESS }?.let { return it }

      ChestExchange.open(context.world, aoi, context.entityId, chest)?.let { exchange ->
        needs.forEach { (itemId, amount) ->
          CarrierWork.take(context, handover, exchange, exchange.contents.getItems().filter { it.itemId == itemId }, amount)
        }
      }

      taken = true
      return Status.SUCCESS
    }

    override fun toString(): String = "Restock(${chest.structureId})"
  }

  /** Running while the repair goes on; `RepairSystem` ends it when the building is whole or the stock is used up. */
  private class Repair(private val repair: OpenRepair, private val repairs: StructureRepairs) : BtNode {
    private var started = false

    override fun tick(context: BtContext): Status {
      if (started) return if (repairs.isRepairing(context.world, context.entityId, repair)) Status.RUNNING else Status.SUCCESS

      if (!repairs.start(context.world, context.entityId, repair)) {
        // Mostly no materials in its bag: it looks past this building for a while rather than try it again and again.
        val givenUp = context.memory.get(BestiaDomain.GIVEN_UP_REPAIRS).orEmpty()
        context.memory.set(BestiaDomain.GIVEN_UP_REPAIRS, givenUp + repair.structureId, BestiaDomain.GIVEN_UP_REPAIRS.retain)
        return Status.FAILURE
      }
      started = true
      return Status.RUNNING
    }

    override fun toString(): String = "Repair(${repair.structureId})"
  }

  private companion object {
    /** Inside the reach to repair, with a tile to spare for the building's own footprint. */
    const val REACH = PlayerStructureService.RANGE_TILES - 1
  }
}
