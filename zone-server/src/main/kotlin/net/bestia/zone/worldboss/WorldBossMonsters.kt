package net.bestia.zone.worldboss

import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service

/**
 * Which world boss of the chronicle a boss species is. Each species wakes at most once in a world, so a living boss,
 * wherever it stands, is known by its species alone: the one freed from a seal has no den to tell.
 */
@Service
class WorldBossMonsters(
  private val worldService: WorldService,
  private val bestiaCatalogue: BestiaCatalogue,
) {

  @Volatile
  private var bySpecies: Map<Long, Int>? = null

  /** The index into `Chronicle.monsters` of the boss of [speciesId], or null for a species that is no world boss here. */
  fun monsterOf(speciesId: Long): Int? = index()[speciesId]

  /** Every world boss species of this world, with its index into `Chronicle.monsters`. */
  fun all(): Map<Long, Int> = index()

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    bySpecies = null
  }

  private fun index(): Map<Long, Int> {
    bySpecies?.let { return it }

    val idByIdentifier = bestiaCatalogue.all().associate { it.identifier to it.id }
    val built = worldService.generated.world.chronicle.monsters
      .mapNotNull { monster -> idByIdentifier[monster.boss.identifier]?.let { it to monster.index } }
      .toMap()
    bySpecies = built

    return built
  }
}
