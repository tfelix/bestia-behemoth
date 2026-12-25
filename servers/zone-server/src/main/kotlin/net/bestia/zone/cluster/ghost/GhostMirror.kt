package net.bestia.zone.cluster.ghost

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.core.instrument.MeterRegistry
import net.bestia.zone.ecs.codec.ComponentCodec
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import kotlin.reflect.KClass
import org.springframework.stereotype.Component as SpringComponent

/**
 * The neighbour's side: keeps a [Ghost] for each entity another node shows it, and drops the ghost when that
 * node says so or says nothing any more. On the tick, between the systems.
 */
@SpringComponent
class GhostMirror(
  meters: MeterRegistry,
  private val now: () -> Long = System::nanoTime,
) {

  private class Held(val ownerNodeId: Int, var types: Set<KClass<out Component>>, var heardAtNanos: Long)

  private val held = HashMap<EntityId, Held>()

  init {
    meters.gauge("zone.ghosts.held", this) { it.count.toDouble() }
  }

  @Volatile
  private var count = 0

  fun show(world: World, ownerNodeId: Int, image: GhostImage) {
    val id = image.entityId
    val components = image.components.map(ComponentCodec::decode)
    // Something here took the ghost out of the world. Its owner still shows it, so it stands again.
    val ghost = held[id]?.takeIf { world.isGhost(id) }

    if (ghost == null) {
      // The entity itself lives here, for example while it changes its node. Its owner's copy means nothing then.
      if (world.isAlive(id)) return

      world.createEntity(id) { created ->
        // First, so that the components arrive as a ghost's and bring nothing along, see `BringsAlong`.
        add(created, Ghost(ownerNodeId))
        components.forEach { add(created, it) }
      }
      held[id] = Held(ownerNodeId, components.mapTo(HashSet()) { it::class }, now())
      count = held.size
      return
    }

    val types = components.mapTo(HashSet()) { it::class }
    (ghost.types - types).forEach { world.remove(id, it) }
    components.forEach { replace(world, id, it) }
    ghost.types = types
    ghost.heardAtNanos = now()
  }

  private fun replace(world: World, id: EntityId, component: Component) {
    val standsAt = world.get(id, Position::class)
    if (component is Position && standsAt != null) {
      // Written through, so that the area index hears of the move as it does of a step.
      standsAt.x = component.x
      standsAt.y = component.y
      standsAt.z = component.z
      return
    }

    world.add(id, component)
  }

  fun drop(world: World, id: EntityId) {
    if (held.remove(id) == null) return

    // Evicted, not destroyed: the entity lives on where it is simulated.
    world.evict(id)
    count = held.size
  }

  fun dropAllOf(world: World, ownerNodeId: Int) {
    held.filterValues { it.ownerNodeId == ownerNodeId }.keys.forEach { drop(world, it) }
  }

  /** A ghost whose owner tells nothing any more is out of date, and its owner may be gone. */
  fun dropTheSilent(world: World) {
    if (held.isEmpty()) return

    val deadline = now() - KEPT_NANOS
    val silent = held.filterValues { it.heardAtNanos < deadline }.keys
    if (silent.isNotEmpty()) LOG.debug { "Dropping ${silent.size} ghosts their owner is silent about" }
    silent.forEach { drop(world, it) }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    const val KEPT_NANOS = 3 * GhostFeed.REPEAT_NANOS
  }
}
