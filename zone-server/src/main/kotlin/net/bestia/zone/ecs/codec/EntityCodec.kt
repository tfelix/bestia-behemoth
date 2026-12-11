package net.bestia.zone.ecs.codec

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import java.util.concurrent.ConcurrentHashMap

/** Takes an entity apart for another node and puts it together there under the same id. */
object EntityCodec {

  private val carried = ConcurrentHashMap<Class<*>, Boolean>()

  /** On the tick, or with the world to oneself. The entity stays as it is: whoever sends it away evicts it. */
  fun encode(world: World, id: EntityId): EntityImage {
    val (travelling, staying) = world.componentsOf(id).partition { isCarried(it.javaClass) }

    return EntityImage(id, travelling.map(ComponentCodec::encode), staying.map { it.javaClass.name })
  }

  /** Creates the entity under the id it had. Fails when that id lives here already. */
  fun decode(world: World, image: EntityImage): EntityId {
    val components = image.components.map(ComponentCodec::decode)

    return world.createEntity(image.id) { id -> components.forEach { add(id, it) } }
  }

  /** A component stays behind when it says so, or when it holds something no node can be sent. */
  fun isCarried(type: Class<out Component>): Boolean {
    return carried.computeIfAbsent(type) {
      !type.isAnnotationPresent(NotHandedOver::class.java) && HandoverCheck.problemsOf(type).isEmpty()
    }
  }
}
