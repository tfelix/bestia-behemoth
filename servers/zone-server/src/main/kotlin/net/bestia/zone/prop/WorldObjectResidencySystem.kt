package net.bestia.zone.prop

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.InsideBuilding
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.PropVitality
import net.bestia.zone.entity.ecs.StaticSync
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.entity.ecs.WorldObjectIdentity
import net.bestia.zone.script.ecs.ScriptComponent
import net.bestia.zone.world.stream.ChunkStreamConfig
import net.bestia.zone.world.anchor.AnchorResidencySystem
import net.bestia.zone.world.stream.ChunkStreamSystem
import org.springframework.stereotype.Component
import net.bestia.zone.ecs.core.System as EcsSystem
import net.bestia.zone.ground.GroundOverlaySystem

/**
 * Brings static entities into existence behind the terrain, and takes them out behind it too.
 *
 * ### Why a system rather than the callback itself
 *
 * `ChunkSubscriptionService`'s callbacks fire from inside `ChunkStreamSystem.update`, while systems are
 * iterating. `World.create` is immediate but `add` is deferred to the end of the tick, so materialising in the
 * callback would mint ids now and attach components later - benign today and fragile. The established pattern
 * is `ChunkService.onChunkChanged`'s: *"the listener runs on the tick thread inside the edit, so it must be
 * cheap and must not itself edit: mark something stale and return."*
 *
 * ### After the chunk stream
 *
 * After `ChunkStreamSystem`, so the terrain a prop stands on goes out first and the props follow in the same
 * tick.
 *
 * Deliberately **before** `PersistAndRemoveSystem` (a later phase), which is irrelevant while props carry no
 * `Persistent` - and they must not: `EntityPersistenceService`'s ninety-second sweep would snapshot every resident prop
 * and write a row for each, 99.99% of which are pristine.
 */
@Component
class WorldObjectResidencySystem(
  private val residency: WorldObjectResidencyService,
  private val settings: ChunkStreamConfig
) : EcsSystem {
  override val phase = Phase.WORLD
  // After the anchors as well: their holds queue work in the service this drains, which is not thread safe.
  override val after = setOf(ChunkStreamSystem::class, AnchorResidencySystem::class)
  override val before = setOf(GroundOverlaySystem::class)

  override val schedule: Schedule = Schedule.EveryTick

  // The identity for the owner each batch entry names.
  override val reads: ComponentClassSet = setOf(PropPose::class, PlayerStructureIdentity::class)

  override val writes: ComponentClassSet = setOf(
    PropPose::class,
    StaticVisual::class,
    PropVitality::class,
    WorldObjectIdentity::class,
    InsideBuilding::class,
    ScriptComponent::class,
    StaticSync::class
  )

  override fun update(world: World, deltaTime: Float) {
    // Both, because a drain does two jobs and only one of them is queued work. The second player into a wood
    // is served a column the first already materialised, so nothing is pending and a batch is still owed -
    // gating on `pending` alone left them looking at bare ground under trees everyone else could see.
    if (residency.pending == 0 && residency.awaitingBatches == 0) return

    val (loaded, released) = residency.drain(world, settings.chunksPerTickPerPlayer, MOST_COLUMNS_PER_TICK)

    if (loaded > 0 || released > 0) {
      LOG.trace {
        "static entities: +$loaded columns, -$released columns, ${residency.residentEntities} resident " +
            "over ${residency.residentColumns} columns, ${residency.pending} queued"
      }
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    /** Also how many columns wait at the chunk workers at once, where they stand in line with the terrain. */
    const val MOST_COLUMNS_PER_TICK = 16
  }
}
