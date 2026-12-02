package net.bestia.zone.prop.device

import net.bestia.bnet.proto.BestiaEggProto
import net.bestia.bnet.proto.DeviceStateSmsgProto

/**
 * A device as its owner's window shows it: what can be loaded, what it works on, what waits to be taken out.
 * Built by the [Device] whenever it is sent, never stored.
 */
data class DeviceView(
  val inputs: List<Input> = emptyList(),
  val jobs: List<Job> = emptyList(),
  val output: List<Stack> = emptyList(),
  /** Items the output holds at most, over every stack; 0 for a device without one. */
  val outputCapacity: Int = 0,
  val pause: DevicePause = DevicePause.NONE,
) {

  /** One slot to load. A pile holds one item at a time; a unique item comes with its [uniqueId]. */
  data class Input(
    val accepts: List<Long>,
    val capacity: Int,
    val itemId: Long = 0L,
    val amount: Int = 0,
    val uniqueId: Long = 0L,
    /** Whether the owner may take it back out. */
    val takeable: Boolean = false,
    /** A Bestia egg in the slot, described for its owner; null for anything else. */
    val egg: BestiaEggProto.BestiaEgg? = null,
  )

  data class Job(val doneMillis: Long, val totalMillis: Long, val itemId: Long = 0L)

  data class Stack(val itemId: Long, val amount: Int)

  val outputAmount: Int get() = output.sumOf { it.amount }
}

/** Why a device stands still. */
enum class DevicePause(val wire: DeviceStateSmsgProto.DevicePause) {
  NONE(DeviceStateSmsgProto.DevicePause.DEVICE_PAUSE_NONE),
  OUTPUT_FULL(DeviceStateSmsgProto.DevicePause.DEVICE_PAUSE_OUTPUT_FULL),
  NO_INPUT(DeviceStateSmsgProto.DevicePause.DEVICE_PAUSE_NO_INPUT),
  NO_MANA(DeviceStateSmsgProto.DevicePause.DEVICE_PAUSE_NO_MANA),
  NO_BESTIA_SLOT(DeviceStateSmsgProto.DevicePause.DEVICE_PAUSE_NO_BESTIA_SLOT),
}
