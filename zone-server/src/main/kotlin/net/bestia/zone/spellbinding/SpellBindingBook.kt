package net.bestia.zone.spellbinding

import net.bestia.zone.ecs.core.EntityIdGenerator
import net.bestia.zone.ecs.core.SnowflakeEntityIdGenerator
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * Every master's bindings, in memory, so the limit and the release menu need no database. The `spell_binding` rows
 * stay the truth: [SpellBindingBootRunner][net.bestia.zone.boot.SpellBindingBootRunner] loads this from them.
 */
@Component
class SpellBindingBook(
  private val ids: EntityIdGenerator = SnowflakeEntityIdGenerator(),
) {

  /** Where one binding waits: a glyph on the ground, or an item instance. */
  data class Entry(
    val bound: BoundSpell,
    val glyphId: EntityId? = null,
    val position: Vec3L? = null,
    val itemUniqueId: Long? = null,
  )

  private val byMaster = ConcurrentHashMap<Long, List<Entry>>()
  private val byItem = ConcurrentHashMap<Long, Entry>()

  fun newId(): Long {
    return ids.nextId()
  }

  /** Oldest first. */
  fun of(masterId: Long): List<Entry> {
    return byMaster[masterId].orEmpty()
  }

  fun find(masterId: Long, bindingId: Long): Entry? {
    return of(masterId).find { it.bound.id == bindingId }
  }

  fun byItem(uniqueId: Long): Entry? {
    return byItem[uniqueId]
  }

  fun hasItemBindings(): Boolean {
    return byItem.isNotEmpty()
  }

  fun add(entry: Entry) {
    entry.itemUniqueId?.let { byItem[it] = entry }
    byMaster.merge(entry.bound.owner.masterId, listOf(entry)) { old, new -> (old + new).sortedBy { it.bound.boundAt } }
  }

  /** Forgets the bindings that wait on the ground at the places [isLeaving] names. Their saved rows stay. */
  fun forgetOnGround(isLeaving: (Vec3L) -> Boolean) {
    for (masterId in byMaster.keys) {
      byMaster.computeIfPresent(masterId) { _, entries ->
        entries.filterNot { it.position?.let(isLeaving) == true }.ifEmpty { null }
      }
    }
  }

  fun remove(masterId: Long, bindingId: Long): Entry? {
    var removed: Entry? = null
    byMaster.computeIfPresent(masterId) { _, entries ->
      removed = entries.find { it.bound.id == bindingId }
      (entries - setOfNotNull(removed)).ifEmpty { null }
    }
    removed?.itemUniqueId?.let { byItem.remove(it, removed) }

    return removed
  }
}
