package net.bestia.zone.artificer.harvester

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.device.Device
import net.bestia.zone.prop.device.DeviceBag
import net.bestia.zone.prop.device.DeviceView
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/**
 * The Mana Harvester in the shared device window: one input for mana dust, one crystal growing at a time, and a
 * tray of crystals to take out. Whenever the owner loads or empties it, its rank follows their Mana Harvester level.
 */
@Component
class HarvesterDevice(
  private val harvesters: Harvesters,
  private val work: HarvesterWork,
  private val config: HarvesterConfig,
  private val bag: DeviceBag,
  private val skill: ManaHarvesterSkill,
  private val clock: Clock = Clock.systemUTC(),
) : Device {

  override val kind = StaticEntityKind.MANA_HARVESTER

  override fun view(world: World, device: StructureEntry): DeviceView {
    val harvester = harvesters.of(device.id)
    val now = clock.instant()

    val job = if (harvester.isGrowing) {
      val started = harvester.jobStartedAt ?: now
      DeviceView.Job(
        doneMillis = Duration.between(started, now).toMillis().coerceAtLeast(0L),
        totalMillis = Duration.between(started, harvester.jobDueAt).toMillis().coerceAtLeast(1L),
      )
    } else {
      null
    }

    return DeviceView(
      inputs = listOf(
        DeviceView.Input(
          accepts = work.seedIds,
          capacity = config.inputCapacity,
          itemId = harvester.seedItemId,
          amount = harvester.seedAmount,
          takeable = true,
        )
      ),
      jobs = listOfNotNull(job),
      output = trayOf(harvester),
      outputCapacity = config.trayCapacity,
      pause = work.pauseOf(harvester, device.position),
    )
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
    if (input != 0 || uniqueId != 0L || itemId !in work.seedIds) return OpError.DEVICE_NOT_POSSIBLE

    val harvester = harvesters.of(device.id)
    if (harvester.seedItemId != 0L && harvester.seedItemId != itemId) return OpError.DEVICE_INPUT_FULL
    val room = config.inputCapacity - harvester.seedAmount
    if (room <= 0) return OpError.DEVICE_INPUT_FULL

    val loading = amount.coerceAtMost(room)
    if (!bag.take(world, masterEntityId, itemId, loading)) return OpError.DEVICE_NOT_POSSIBLE

    val loaded = harvester.copy(
      seedItemId = itemId,
      seedAmount = harvester.seedAmount + loading,
      rank = rankOf(world, masterEntityId, harvester),
    )
    harvesters.put(loaded)
    work.advance(loaded, device.position)

    return null
  }

  override fun takeOutput(world: World, masterEntityId: EntityId, device: StructureEntry, stack: Int?): OpError? {
    val harvester = work.advance(harvesters.of(device.id), device.position).first
    val tray = trayOf(harvester)
    val taken = if (stack == null) tray else listOfNotNull(tray.getOrNull(stack))
    if (taken.isEmpty()) return OpError.DEVICE_NOT_POSSIBLE
    if (!bag.fits(world, masterEntityId, taken)) return OpError.DEVICE_NO_ROOM

    bag.give(world, masterEntityId, taken)
    val left = harvester.tray.filterKeys { itemId -> taken.none { it.itemId == itemId } }
    val emptied = harvester.copy(tray = left, rank = rankOf(world, masterEntityId, harvester))
    harvesters.put(emptied)
    // A full tray had stopped it; with room again it goes on.
    work.advance(emptied, device.position)

    return null
  }

  override fun takeInput(world: World, masterEntityId: EntityId, device: StructureEntry, input: Int): OpError? {
    val harvester = harvesters.of(device.id)
    if (input != 0 || harvester.seedAmount <= 0) return OpError.DEVICE_NOT_POSSIBLE

    val dust = listOf(DeviceView.Stack(harvester.seedItemId, harvester.seedAmount))
    if (!bag.fits(world, masterEntityId, dust)) return OpError.DEVICE_NO_ROOM

    bag.give(world, masterEntityId, dust)
    // The crystal growing keeps the seed it already took.
    harvesters.put(harvester.copy(seedItemId = 0L, seedAmount = 0))

    return null
  }

  /** The tray lowest crystal first, the order the window lists and takes it in. */
  private fun trayOf(harvester: Harvester): List<DeviceView.Stack> =
    harvester.tray.entries
      .sortedBy { work.tierOf(it.key) }
      .map { (itemId, amount) -> DeviceView.Stack(itemId, amount) }

  private fun rankOf(world: World, masterEntityId: EntityId, harvester: Harvester): Int =
    skill.levelOf(world.get(masterEntityId, KnownSkills::class)).takeIf { it > 0 } ?: harvester.rank
}
