package net.bestia.zone.breeding

import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.device.DevicePause
import net.bestia.zone.prop.device.DeviceStateSender
import net.bestia.zone.prop.device.DeviceView
import org.springframework.stereotype.Component
import java.time.Clock

/**
 * An Incubator as the shared device window shows it: one slot for an egg, the hatching as its job, and nothing to
 * take out, since what hatches joins the master's Bestias. Sent to its owner on every change.
 */
@Component
class IncubatorStates(
  private val structures: PlayerStructureRegistry,
  private val incubators: Incubators,
  private val itemTemplates: ItemTemplateRegistry,
  private val breeding: BreedingStateSender,
  private val devices: DeviceStateSender,
  private val clock: Clock = Clock.systemUTC(),
) {

  fun send(world: World, structureId: Long) {
    val entry = structures.of(structureId) ?: return
    devices.send(entry, view(world, entry))
  }

  fun view(world: World, entry: StructureEntry): DeviceView {
    val eggItemId = itemTemplates.idOf(BreedingFarmService.BESTIA_EGG) ?: 0L
    val incubator = incubators.of(entry.id)
    val egg = incubator.egg
    val now = clock.instant()
    val readsExactIvs = entry.ownerAccountId?.let { breeding.readsExactIvs(world, it) } ?: false

    val input = DeviceView.Input(
      accepts = listOf(eggItemId),
      capacity = 1,
      itemId = if (egg != null) eggItemId else 0L,
      amount = if (egg != null) 1 else 0,
      uniqueId = egg?.instanceId ?: 0L,
      takeable = egg != null && !incubator.hatching,
      egg = egg?.toBnet(readsExactIvs, incubator.hatchedMillisAt(now)),
    )
    // Real time at this incubator's speed, so the window's bar runs at the speed the clock does.
    val left = incubator.remainingAt(now).toMillis()
    val speed = 100 - incubator.reductionPercent.coerceIn(0, BreedingTimes.MAX_REDUCTION_PERCENT)
    val jobs = egg?.let {
      val total = it.hatchMillis * speed / 100
      listOf(DeviceView.Job(doneMillis = total - left, totalMillis = total, itemId = eggItemId))
    }.orEmpty()

    return DeviceView(
      inputs = listOf(input),
      jobs = jobs,
      pause = when {
        incubator.waitingForSlot -> DevicePause.NO_BESTIA_SLOT
        egg == null -> DevicePause.NO_INPUT
        else -> DevicePause.NONE
      },
    )
  }
}
