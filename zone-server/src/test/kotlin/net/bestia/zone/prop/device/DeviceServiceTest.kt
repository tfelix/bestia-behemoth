package net.bestia.zone.prop.device

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.bnet.proto.DeviceStateSmsgProto
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.SMSG
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.assertThrows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceServiceTest {

  /** Holds one pile in, one stack out: just enough to drive the window. */
  private class StubDevice : Device {
    override val kind = StaticEntityKind.INCUBATOR
    var loaded = 0
    var waiting = 3
    var refusal: OpError? = null

    override fun view(world: World, device: StructureEntry) = DeviceView(
      inputs = listOf(DeviceView.Input(accepts = listOf(ESSENCE), capacity = 20, itemId = ESSENCE, amount = loaded)),
      jobs = listOf(DeviceView.Job(doneMillis = 1_000, totalMillis = 4_000, itemId = CRYSTAL)),
      output = listOf(DeviceView.Stack(CRYSTAL, waiting)),
      outputCapacity = 20,
      pause = if (loaded == 0) DevicePause.NO_INPUT else DevicePause.NONE,
    )

    override fun load(world: World, masterEntityId: EntityId, device: StructureEntry, input: Int, itemId: Long, amount: Int, uniqueId: Long): OpError? {
      refusal?.let { return it }
      loaded += amount
      return null
    }

    override fun takeOutput(world: World, masterEntityId: EntityId, device: StructureEntry, stack: Int?): OpError? {
      waiting = 0
      return null
    }
  }

  private val world = testWorld()
  private val device = StubDevice()
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val entries = mutableListOf<StructureEntry>()
  private val registry = mockk<PlayerStructureRegistry> {
    every { of(any()) } answers { entries.firstOrNull { it.id == firstArg<Long>() } }
  }
  private val devices = DeviceService(listOf(device), registry, DeviceStateSender(out))

  private fun master(masterId: Long, x: Long) = world.createEntity { id ->
    add(id, Master(masterId = masterId))
    add(id, Position(x, 0, 0))
  }

  private fun deviceOf(ownerMasterId: Long, kind: StaticEntityKind = StaticEntityKind.INCUBATOR, building: Boolean = false) =
    StructureEntry(
      id = 7L, kind = kind, ownerMasterId = ownerMasterId, ownerAccountId = ACCOUNT, position = Vec3L(0, 0, 0), yaw = 0f,
      totalBuildSeconds = if (building) 10f else 0f,
    ).also { entries.add(it) }

  private fun sent(): DeviceStateSMSG {
    val message = slot<SMSG>()
    verify { out.sendToPlayer(ACCOUNT, capture(message)) }
    return message.captured as DeviceStateSMSG
  }

  @Test
  fun `clicking opens the window on what the device holds, for its owner next to it`() {
    deviceOf(ownerMasterId = 1L)

    assertNull(devices.open(world, master(1L, x = 2), 7L))

    val state = sent()
    assertTrue(state.opened)
    assertEquals(StaticEntityKind.INCUBATOR, state.kind)
    assertEquals(3, state.view.outputAmount)
  }

  @Test
  fun `a stranger, an owner too far away, a building site and a kind with no device are refused`() {
    deviceOf(ownerMasterId = 1L)
    assertEquals(OpError.DEVICE_NOT_POSSIBLE, devices.open(world, master(2L, x = 0), 7L))
    assertEquals(OpError.DEVICE_NOT_POSSIBLE, devices.open(world, master(1L, x = 4), 7L))

    entries.clear()
    deviceOf(ownerMasterId = 1L, building = true)
    assertEquals(OpError.DEVICE_NOT_POSSIBLE, devices.open(world, master(1L, x = 0), 7L))

    entries.clear()
    deviceOf(ownerMasterId = 1L, kind = StaticEntityKind.FORGE)
    assertEquals(OpError.DEVICE_NOT_POSSIBLE, devices.load(world, master(1L, x = 0), 7L, 0, ESSENCE, 5, 0L))

    verify(exactly = 0) { out.sendToPlayer(any(), any<SMSG>()) }
  }

  @Test
  fun `loading and taking send the new state without opening the window`() {
    deviceOf(ownerMasterId = 1L)
    val owner = master(1L, x = 1)

    assertNull(devices.load(world, owner, 7L, 0, ESSENCE, 5, 0L))
    assertEquals(5, device.loaded)
    assertFalse(sent().opened)

    assertNull(devices.take(world, owner, 7L, DeviceTake.AllOutput))
    assertEquals(0, device.waiting)
  }

  @Test
  fun `a refusal from the device is passed on and sends nothing, and nothing is loaded without an amount`() {
    deviceOf(ownerMasterId = 1L)
    val owner = master(1L, x = 0)
    device.refusal = OpError.DEVICE_INPUT_FULL

    assertEquals(OpError.DEVICE_INPUT_FULL, devices.load(world, owner, 7L, 0, ESSENCE, 5, 0L))
    assertEquals(OpError.DEVICE_NOT_POSSIBLE, devices.load(world, owner, 7L, 0, ESSENCE, 0, 0L))
    assertEquals(OpError.DEVICE_NOT_POSSIBLE, devices.take(world, owner, 7L, DeviceTake.Input(0)))

    verify(exactly = 0) { out.sendToPlayer(any(), any<SMSG>()) }
  }

  @Test
  fun `two devices of one kind fail the boot`() {
    assertThrows<IllegalArgumentException> { DeviceService(listOf(StubDevice(), StubDevice()), registry, DeviceStateSender(out)) }
  }

  @Test
  fun `the state goes on the wire with every part of the view`() {
    val view = StubDevice().apply { loaded = 4 }.view(world, deviceOf(ownerMasterId = 1L))
    val wire = DeviceStateSMSG(7L, StaticEntityKind.INCUBATOR, view, opened = true).toBnetEnvelope().deviceState

    assertEquals("INCUBATOR", wire.kind)
    assertTrue(wire.opened)
    assertEquals(listOf(ESSENCE.toInt()), wire.inputsList.single().acceptsList)
    assertEquals(4, wire.inputsList.single().amount)
    assertEquals(4_000, wire.jobsList.single().totalMillis)
    assertEquals(CRYSTAL.toInt(), wire.outputList.single().itemId)
    assertEquals(20, wire.outputCapacity)
    assertEquals(DeviceStateSmsgProto.DevicePause.DEVICE_PAUSE_NONE, wire.pause)
  }

  private companion object {
    const val ACCOUNT = 11L
    const val ESSENCE = 247L
    const val CRYSTAL = 6L
  }
}
