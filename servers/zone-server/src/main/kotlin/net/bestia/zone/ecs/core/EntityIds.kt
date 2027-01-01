package net.bestia.zone.ecs.core

import net.bestia.zone.util.EntityId

/** A list of entity ids that is filled anew again and again, and so boxes none and keeps its memory. */
class EntityIds {

  private var ids = LongArray(INITIAL_CAPACITY)

  var size = 0
    private set

  operator fun get(index: Int): EntityId {
    check(index < size) { "No entity id at $index, there are only $size" }
    return ids[index]
  }

  fun add(id: EntityId) {
    if (size == ids.size) ids = ids.copyOf(size * 2)
    ids[size++] = id
  }

  fun clear() {
    size = 0
  }

  private companion object {
    const val INITIAL_CAPACITY = 256
  }
}
