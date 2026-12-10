package net.bestia.zone.item.ecs

import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/** Where and when an item copy was found, and by whom. */
data class CopyOrigin(val worldName: String, val foundBy: String, val foundAt: Instant)

/**
 * Where [Inventory] finds the origin of an item copy, like a card's. Installed at startup like [ItemTitles], so
 * the item slice never names the slice that keeps it.
 */
fun interface ItemOrigins {

  fun of(uniqueId: Long): CopyOrigin?

  companion object {
    /** Static because component messages are built without the container. */
    private val sources = CopyOnWriteArrayList<ItemOrigins>()

    fun install(source: ItemOrigins) {
      sources.addIfAbsent(source)
    }

    /** Read on every inventory sync. */
    fun originOf(uniqueId: Long): CopyOrigin? = sources.firstNotNullOfOrNull { it.of(uniqueId) }
  }
}
