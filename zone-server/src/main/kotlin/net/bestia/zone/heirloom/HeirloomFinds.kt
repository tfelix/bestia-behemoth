package net.bestia.zone.heirloom

import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * A master who looks for a family's heirloom finds it with the fallen soldier. Everybody else finds bones.
 * Tick thread.
 */
@Component
class HeirloomFinds(
  private val heirlooms: Heirlooms,
  private val items: HeirloomItems,
  private val seekers: List<HeirloomSeekers> = emptyList(),
) {

  /** Gives the master at [masterEntity] their copy of what lies at [remains], when they look for it and carry none. */
  fun search(world: World, masterEntity: EntityId, remains: WorldTarget) {
    val heirloom = heirlooms.at(remains) ?: return
    val masterId = world.get(masterEntity, Master::class)?.masterId ?: return
    if (seekers.none { it.isSeeking(world, masterEntity, heirloom) }) return
    if (items.hasCopy(masterId, heirloom)) return

    val copy = items.copyFor(masterId, heirloom) ?: return
    // Added to whatever the master is already due this tick, because a second intent would replace the first.
    val due = world.get(masterEntity, CreateItemsIntent::class)?.grants.orEmpty()
    world.add(masterEntity, CreateItemsIntent(due + copy))
  }
}
