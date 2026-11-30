package net.bestia.zone.prop.device

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.util.EntityId

/**
 * A structure its owner loads and comes back to later, such as a Mana Harvester. Every one shares a window: the
 * device says what it holds as a [DeviceView], and the window loads and empties it through the calls below.
 *
 * [DeviceService] has already checked that [masterEntityId] owns the device and stands next to it, and sends the
 * new state after a call that returns null. A device that changes on its own - a crystal grown - sends it itself,
 * through [DeviceStateSender]. Clicking the device opens the window through a [DeviceInteraction] of its kind.
 */
interface Device {

  val kind: StaticEntityKind

  fun view(world: World, device: StructureEntry): DeviceView

  /**
   * Puts [amount] of [itemId] from the master's bag into [input], or the one instance [uniqueId] when it is not 0.
   *
   * @return the refusal, or null when it went in
   */
  fun load(
    world: World,
    masterEntityId: EntityId,
    device: StructureEntry,
    input: Int,
    itemId: Long,
    amount: Int,
    uniqueId: Long,
  ): OpError?

  /** Moves one output stack, or every stack when [stack] is null, into the master's bag. */
  fun takeOutput(world: World, masterEntityId: EntityId, device: StructureEntry, stack: Int?): OpError?

  /** Gives back what is in [input]. Most devices keep what was loaded. */
  fun takeInput(world: World, masterEntityId: EntityId, device: StructureEntry, input: Int): OpError? =
    OpError.DEVICE_NOT_POSSIBLE
}
