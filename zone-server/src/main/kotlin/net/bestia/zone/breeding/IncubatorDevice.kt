package net.bestia.zone.breeding

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.breeding.persistence.BestiaEggRepository
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.device.Device
import net.bestia.zone.prop.device.DeviceView
import net.bestia.zone.util.EntityId
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component

/**
 * An Incubator in the shared device window: an egg goes into its one slot and comes back out, and the hatching is its
 * job. What the egg holds is read from its row, so loading one finishes off the tick.
 */
@Component
class IncubatorDevice(
  private val incubators: IncubatorService,
  private val states: IncubatorStates,
  private val eggs: BestiaEggRepository,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val worldView: WorldView,
  private val out: OutMessageProcessor,
) : Device {

  override val kind = StaticEntityKind.INCUBATOR

  override fun view(world: World, device: StructureEntry): DeviceView {
    return states.view(world, device)
  }

  override fun load(
    world: World,
    masterEntityId: EntityId,
    device: StructureEntry,
    input: Int,
    itemId: Long,
    amount: Int,
    uniqueId: Long,
  ): OpError? {
    val holds = world.get(masterEntityId, Inventory::class)?.getItems()?.any { it.uniqueId == uniqueId && uniqueId != 0L }
    if (input != 0 || holds != true) return OpError.DEVICE_NOT_POSSIBLE

    val accountId = world.get(masterEntityId, Account::class)?.accountId
    asyncJobExecutor.submit(device.ownerMasterId) {
      val egg = eggs.findByIdOrNull(uniqueId)?.let(EggSummary::of)
      worldView.modify(masterEntityId) { id ->
        val refusal = if (egg == null) OpError.DEVICE_NOT_POSSIBLE else incubators.place(this, id, device.id, egg)
        if (refusal != null && accountId != null) out.sendToPlayer(accountId, OperationErrorSMSG(refusal))
      }
    }

    return null
  }

  /** Nothing comes out of an Incubator but the hatchling, which joins the master's Bestias by itself. */
  override fun takeOutput(world: World, masterEntityId: EntityId, device: StructureEntry, stack: Int?): OpError? {
    return OpError.DEVICE_NOT_POSSIBLE
  }

  /** Takes the egg back out, with the warmth it gathered kept in it. */
  override fun takeInput(world: World, masterEntityId: EntityId, device: StructureEntry, input: Int): OpError? {
    return incubators.takeEgg(world, masterEntityId, device.id)
  }
}
