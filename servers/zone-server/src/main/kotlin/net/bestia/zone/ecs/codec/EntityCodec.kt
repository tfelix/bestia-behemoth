package net.bestia.zone.ecs.codec

import net.bestia.zone.ecs.core.BringsAlong
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap

/** Takes an entity apart for another node and puts it together there under the same id. */
@Service
class EntityCodec(porters: List<ComponentPorter<*>>) {

  private val porters = porters.associateBy { it.type.java.name }
  private val carriedAsItIs = ConcurrentHashMap<Class<*>, Boolean>()

  /**
   * On the tick, or with the world to oneself. The entity stays as it is: whoever sends it away evicts it.
   *
   * @throws EntityStaysException when the entity holds state of this node
   */
  fun encode(world: World, id: EntityId): EntityImage {
    val components = world.componentsOf(id)
    components.forEach { component ->
      val mark = CodecTypes.markToStayOf(component.javaClass)
      if (mark != null && mark.keepsEntity) throw EntityStaysException(component.javaClass, mark.reason)
    }

    val packed = components.filter { it.javaClass.name in porters }
    val plain = (components - packed.toSet()).filter { isCarriedAsItIs(it.javaClass) }
    val staying = components - packed.toSet() - plain.toSet()

    return EntityImage(
      id = id,
      components = plain.map(ComponentCodec::encode),
      luggage = packed.associate { it.javaClass.name to ValueCodec.encode(pack(it)) },
      leftBehind = staying.map { it.javaClass.name },
    )
  }

  /** Creates the entity under the id it had. Fails when that id lives here already. */
  fun decode(world: World, image: EntityImage): EntityId {
    val components = image.components.map(ComponentCodec::decode)

    return world.createEntity(image.id) { id ->
      components.forEach { add(id, it) }
      // After the plain components: a porter may read them to build its own.
      for ((type, bytes) in image.luggage) {
        val luggage = checkNotNull(ValueCodec.decode(bytes)) { "Empty luggage for $type" }
        porterOf(type).unpack(this, id, luggage)
      }
      removeWorkDoneBefore(id, components)
    }
  }

  /** What a component brings along is work for a new entity, and this one had it done on its old node. */
  private fun World.removeWorkDoneBefore(id: EntityId, components: List<Component>) {
    val carried = components.mapTo(HashSet()) { it::class }

    components.filterIsInstance<BringsAlong>()
      .map { it.companion::class }
      .filterNot { it in carried }
      .forEach { remove(id, it) }
  }

  /** Whether an entity takes this component along, as it is or packed. */
  fun isCarried(type: Class<out Component>): Boolean {
    return type.name in porters || isCarriedAsItIs(type)
  }

  /** Whether the component travels as its own bytes, with no porter in between. */
  fun isCarriedAsItIs(type: Class<out Component>): Boolean {
    return carriedAsItIs.computeIfAbsent(type) {
      CodecTypes.markToStayOf(type) == null && HandoverCheck.problemsOf(type).isEmpty()
    }
  }

  private fun pack(component: Component): Any {
    @Suppress("UNCHECKED_CAST")
    val porter = porterOf(component.javaClass.name) as ComponentPorter<Component>

    return porter.pack(component)
  }

  private fun porterOf(type: String): ComponentPorter<*> {
    return porters[type] ?: error("No porter on this node for $type")
  }
}
