package net.bestia.zone.prop

/** The structures grouped by one property, so a search looks at one group and not at every wall in the world. */
internal class StructureGroups<K : Any>(private val keyOf: (StructureEntry) -> K?) {

  private val groups = HashMap<K, LinkedHashMap<Long, StructureEntry>>()

  fun of(key: K): Collection<StructureEntry> {
    return groups[key]?.values ?: emptyList()
  }

  /** Either is null for a structure that is new or gone. */
  fun replace(old: StructureEntry?, new: StructureEntry?) {
    val oldKey = old?.let(keyOf)
    val newKey = new?.let(keyOf)

    if (oldKey != null && oldKey != newKey) {
      val group = groups[oldKey]
      group?.remove(old.id)
      if (group?.isEmpty() == true) groups.remove(oldKey)
    }
    if (newKey != null) groups.getOrPut(newKey) { LinkedHashMap() }[new.id] = new
  }
}
