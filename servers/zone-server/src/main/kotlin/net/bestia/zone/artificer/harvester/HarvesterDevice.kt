package net.bestia.zone.artificer.harvester

import net.bestia.protocol.OperationErrorProto.OpError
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

  /** How many loads the database has yet to confirm, by harvester. Unpaid dust must not be taken out. */
  private val openPayments = HashMap<Long, Int>()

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
    if (!payDust(world, masterEntityId, device.id, itemId, loading)) return OpError.DEVICE_NOT_POSSIBLE

    val loaded = harvester.copy(
      seedItemId = itemId,
      seedAmount = harvester.seedAmount + loading,
      rank = rankOf(world, masterEntityId, harvester),
    )
    harvesters.put(loaded)
    work.advance(loaded, device.position)

    return null
  }

  /**
   * Takes [amount] of the dust [seedId] from [holderId]'s bag for the harvester [structureId], whose record the
   * caller changes. The dust leaves the harvester again if the database refuses it.
   *
   * @return false when the bag does not hold it
   */
  fun payDust(world: World, holderId: EntityId, structureId: Long, seedId: Long, amount: Int): Boolean {
    val isTaken = bag.take(
      world, holderId, seedId, amount,
      whenPaid = { closePayment(structureId) },
      whenRefused = {
        closePayment(structureId)
        unload(structureId, amount)
      },
    )
    if (isTaken) openPayments.merge(structureId, 1, Int::plus)

    return isTaken
  }

  private fun closePayment(structureId: Long) {
    openPayments.computeIfPresent(structureId) { _, open -> (open - 1).takeIf { it > 0 } }
  }

  private fun unload(structureId: Long, amount: Int) {
    val harvester = harvesters.all().firstOrNull { it.structureId == structureId } ?: return
    val left = harvester.seedAmount - amount
    // Below zero, the crystal growing took one of the seeds nobody paid for.
    val owed = if (left < 0) harvester.idle() else harvester

    harvesters.put(owed.copy(seedItemId = if (left > 0) harvester.seedItemId else 0L, seedAmount = maxOf(left, 0)))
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
    if (input != 0 || harvester.seedAmount <= 0 || device.id in openPayments) return OpError.DEVICE_NOT_POSSIBLE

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
