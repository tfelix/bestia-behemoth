package net.bestia.zone.item.ecs

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Where [Inventory] finds the own name of an item copy, like a relic's. Each higher slice that hands out named
 * copies installs itself at startup, so the item slice never names it.
 */
fun interface ItemTitles {

  fun of(uniqueId: Long): String?

  companion object {
    /** Static because component messages are built without the container. */
    private val sources = CopyOnWriteArrayList<ItemTitles>()

    fun install(source: ItemTitles) {
      sources.addIfAbsent(source)
    }

    /** A source that stays installed keeps its whole server alive in a JVM that starts several, as the tests do. */
    fun uninstall(source: ItemTitles) {
      sources.remove(source)
    }

    /** Read on every inventory sync. */
    fun titleOf(uniqueId: Long): String? = sources.firstNotNullOfOrNull { it.of(uniqueId) }
  }
}
