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
import net.bestia.zone.ai.domain.bestia.DeviceTending
import net.bestia.zone.ai.domain.bestia.JobChest
import net.bestia.zone.ai.domain.bestia.OpenDevice
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.item.container.ItemHandover
import net.bestia.zone.prop.PlayerStructureService

/**
 * Sees to one of its master's devices, grounding [BestiaDomain.Goals.TEND]: fetches the dust it should be loaded with
 * from the job chest first, walks to it, takes out what it made and loads it. Carrying the crystals to the chest is
 * [BestiaDomain.Goals.HAUL_TO_CHEST]'s business, once every device is seen to.
 *
 * One action rather than a fetch and a load, so the dust in its bag is never mistaken for goods and hauled back.
 */
class TendDeviceActionTemplate(
  private val locomotion: Locomotion,
  private val tending: DeviceTending,
  private val handover: ItemHandover,
  private val aoi: EntityAOIService,
) : ActionTemplate {
  override val id = "tendDevice"

  override fun ground(state: WorldState): List<Action> {
    val position = state.get(BestiaDomain.POSITION) ?: return emptyList()
    val chest = state.get(BestiaDomain.JOB_CHEST)

    return state.get(BestiaDomain.OPEN_DEVICES).orEmpty().map { device ->
      val restock = chest?.takeIf { device.fetch.isNotEmpty() }
      val detour = restock?.let { it.position.distance(position) + it.position.distance(device.position) }
      Action(
        name = "tendDevice(${device.structureId})",
        effects = listOf(Effects.set(BestiaDomain.TENDED, true)),
        cost = { (detour ?: device.position.distance(position)).toFloat() + 1f },
        behavior = {
          sequence {
            if (restock != null) +Restock(restock, device.fetch, locomotion, handover, aoi)
            +MoveTo(device.position, locomotion, arrivalRadius = REACH)
            +Tend(device, tending)
          }
        },
      )
    }
  }

  /**
   * Walks to the chest and takes what it has of the dust the device wants. Done once: the sequence ticks it again on
   * the way to the device, which may be far from the chest.
   */
  private class Restock(
    private val chest: JobChest,
    private val fetch: Map<Long, Int>,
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
        fetch.forEach { (itemId, amount) ->
          CarrierWork.take(context, handover, exchange, exchange.contents.getItems().filter { it.itemId == itemId }, amount)
        }
      }

      taken = true
      return Status.SUCCESS
    }

    override fun toString(): String = "Restock(${chest.structureId})"
  }

  /** Once at the device. Nothing to move is no failure: somebody else may have seen to it in between. */
  private class Tend(private val device: OpenDevice, private val tending: DeviceTending) : BtNode {
    override fun tick(context: BtContext): Status {
      tending.tend(context.world, context.entityId, device)
      return Status.SUCCESS
    }

    override fun toString(): String = "Tend(${device.structureId})"
  }

  private companion object {
    const val REACH = PlayerStructureService.RANGE_TILES - 1
  }
}
