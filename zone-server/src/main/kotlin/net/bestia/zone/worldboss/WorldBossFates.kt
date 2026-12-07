package net.bestia.zone.worldboss

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/**
 * Writes what becomes of a world boss in play into the history: slain, caught, freed from its seal, sealed again.
 * The living chronicle closes or reopens the boss's story from these. Called on the tick; the facts are written
 * behind.
 */
@Service
class WorldBossFates(
  private val monsters: WorldBossMonsters,
  private val chronicle: LivingChronicle,
  private val jobs: AsyncJobExecutor,
  sessions: ConnectionInfoService,
  private val masters: MasterEntityResolver = MasterEntityResolver(sessions),
) {

  /** Players killed the boss of [speciesId], or caught it; [by] did most of it, a master or one of its bestias. */
  fun defeated(world: World, speciesId: Long, by: EntityId?, caught: Boolean) {
    val doer = by?.let { doerOf(world, it) }
    recordAbout(speciesId, if (caught) EventKind.MONSTER_CAUGHT else EventKind.MONSTER_SLAIN, doer)
  }

  /** Its seal broke, and the boss walks the world again. */
  fun freed(speciesId: Long) {
    recordAbout(speciesId, EventKind.MONSTER_AWOKE, by = null)
  }

  /** A ritual held its seal before it broke. */
  fun resealed(speciesId: Long) {
    recordAbout(speciesId, EventKind.MONSTER_SEALED, by = null)
  }

  private fun recordAbout(speciesId: Long, kind: EventKind, by: LivingChronicle.Doer?) {
    val monster = monsters.monsterOf(speciesId) ?: return
    jobs.submit(JOB_KEY) { chronicle.record(kind, listOf(Actor(ActorType.MONSTER, monster)), by = by) }
  }

  private fun doerOf(world: World, entityId: EntityId): LivingChronicle.Doer? {
    val master = masters.masterEntityOf(world, entityId)?.let { world.get(it, Master::class) } ?: return null
    return LivingChronicle.Doer(master.masterId, master.name)
  }

  companion object {
    private const val JOB_KEY = "world-boss-fates"

    /** What [defeated] reads to name the master behind the deed: a system that calls it declares these. */
    val READS: ComponentClassSet = setOf(Master::class, OwnedBestia::class, Account::class)
  }
}
