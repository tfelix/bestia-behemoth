package net.bestia.zone.item.ecs

import net.bestia.zone.cluster.ghost.OwedToOwner
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Items that this node made for an entity of another node: a quest reward for a master whose player drives a
 * bestia here. Only the node that simulates the entity puts them into its bag.
 */
@Component
class OwedItems : OwedToOwner {

  override val kind = 9

  override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
    val made = HashMap<EntityId, ArrayList<CreateItemIntent>>()
    val owners = HashMap<EntityId, Int>()
    world.query(Ghost::class, CreateItemIntent::class).each { id ->
      made.getOrPut(id) { ArrayList() } += get<CreateItemIntent>()
      owners[id] = get<Ghost>().ownerNodeId
    }
    world.query(Ghost::class, CreateItemsIntent::class).each { id ->
      made.getOrPut(id) { ArrayList() } += get<CreateItemsIntent>().grants
      owners[id] = get<Ghost>().ownerNodeId
    }

    for ((id, grants) in made) {
      world.remove(id, CreateItemIntent::class)
      world.remove(id, CreateItemsIntent::class)
      owed(id, owners.getValue(id), ValueCodec.encode(ArrayList(grants)))
    }
  }

  override fun give(world: World, entityId: EntityId, payload: ByteArray) {
    @Suppress("UNCHECKED_CAST")
    val grants = ValueCodec.decode(payload) as List<CreateItemIntent>

    // Added to what the entity is due this tick: a second intent would replace the first.
    val due = world.get(entityId, CreateItemsIntent::class)?.grants.orEmpty()
    world.add(entityId, CreateItemsIntent(due + grants))
  }
}
