package net.bestia.zone.prop.device

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/**
 * The one way into a [Device]: opening its window, loading it and emptying it. Only its owner may, and only from
 * next to it; every device gets that check here, so none can forget it. After a change it sends the new state.
 */
@Service
class DeviceService(
  devices: List<Device>,
  private val structures: PlayerStructureRegistry,
  private val states: DeviceStateSender,
) {

  private val byKind = devices.associateBy { it.kind }

  init {
    val twice = devices.groupBy { it.kind }.filterValues { it.size > 1 }.keys
    require(twice.isEmpty()) { "More than one device for $twice" }
  }

  /** The owner clicked the device: their window opens on what it holds. */
  fun open(world: World, masterEntityId: EntityId, structureId: Long): OpError? {
    val (device, entry) = ownDeviceNear(world, masterEntityId, structureId) ?: return OpError.DEVICE_NOT_POSSIBLE
    states.send(entry, device.view(world, entry), opened = true)

    return null
  }

  /** Every finished device [masterId] owns, wherever it stands, as its window would show it. For the companion app. */
  fun viewsOf(world: World, masterId: Long): List<Pair<StructureEntry, DeviceView>> =
    structures.all()
      .filter { it.ownerMasterId == masterId && !it.isUnderConstruction }
      .sortedBy { it.id }
      .mapNotNull { entry -> byKind[entry.kind]?.let { entry to it.view(world, entry) } }

  fun load(world: World, masterEntityId: EntityId, structureId: Long, input: Int, itemId: Long, amount: Int, uniqueId: Long): OpError? {
    if (amount <= 0 && uniqueId == 0L) return OpError.DEVICE_NOT_POSSIBLE

    return act(world, masterEntityId, structureId) { device, entry ->
      device.load(world, masterEntityId, entry, input, itemId, amount, uniqueId)
    }
  }

  fun take(world: World, masterEntityId: EntityId, structureId: Long, take: DeviceTake): OpError? =
    act(world, masterEntityId, structureId) { device, entry ->
      when (take) {
        is DeviceTake.Output -> device.takeOutput(world, masterEntityId, entry, take.stack)
        DeviceTake.AllOutput -> device.takeOutput(world, masterEntityId, entry, null)
        is DeviceTake.Input -> device.takeInput(world, masterEntityId, entry, take.input)
      }
    }

  private inline fun act(
    world: World,
    masterEntityId: EntityId,
    structureId: Long,
    change: (Device, StructureEntry) -> OpError?,
  ): OpError? {
    val (device, entry) = ownDeviceNear(world, masterEntityId, structureId) ?: return OpError.DEVICE_NOT_POSSIBLE
    val refusal = change(device, entry)
    if (refusal == null) {
      // Read again: the device may have replaced its entry.
      val now = structures.of(structureId) ?: entry
      states.send(now, device.view(world, now))
    }

    return refusal
  }

  private fun ownDeviceNear(world: World, masterEntityId: EntityId, structureId: Long): Pair<Device, StructureEntry>? {
    val entry = structures.of(structureId)?.takeIf { !it.isUnderConstruction } ?: return null
    val device = byKind[entry.kind] ?: return null
    val masterId = world.get(masterEntityId, Master::class)?.masterId
    val at = world.get(masterEntityId, Position::class)?.toVec3L()

    val isOwnerNearby = masterId == entry.ownerMasterId &&
      at != null && at.distance(entry.position) <= PlayerStructureService.RANGE_TILES

    return if (isOwnerNearby) device to entry else null
  }
}

/** What the owner takes out of a device. */
sealed interface DeviceTake {
  data class Output(val stack: Int) : DeviceTake
  data object AllOutput : DeviceTake
  data class Input(val input: Int) : DeviceTake
}
