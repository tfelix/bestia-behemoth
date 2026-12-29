package net.bestia.loadtest.play

import net.bestia.protocol.StateBatchSmsgProto.StateBatchSMSG
import net.bestia.protocol.VanishEntitySmsgProto.VanishKind
import net.bestia.protocol.Vec3OuterClass.Vec3
import java.util.concurrent.ConcurrentHashMap

/** Every entity in one bot's view, kept from the state the zone sends. */
class SeenWorld {

  private val entities = ConcurrentHashMap<Long, SeenEntity>()
  private val killed = ConcurrentHashMap.newKeySet<Long>()

  fun apply(batch: StateBatchSMSG) {
    for (update in batch.updatesList) {
      if (update.hasVanish()) {
        forget(update.entityId, update.vanish.kind)
        continue
      }
      val entity = entities.computeIfAbsent(update.entityId) { SeenEntity(it) }
      update.componentsList.forEach(entity::apply)
    }
  }

  fun entity(id: Long): SeenEntity {
    return entities.computeIfAbsent(id) { SeenEntity(it) }
  }

  fun isInView(id: Long): Boolean {
    return entities.containsKey(id)
  }

  /** Whether the entity left the view by dying. True once per death. */
  fun wasKilled(id: Long): Boolean {
    return killed.remove(id)
  }

  /** Those that match [wanted] within [metres] of [from], nearest first. */
  fun near(from: Vec3, metres: Double, wanted: (SeenEntity) -> Boolean): List<SeenEntity> {
    return entities.values
      .mapNotNull { entity -> entity.tile?.let { entity to Tiles.metresBetween(from, it) } }
      .filter { (entity, distance) -> distance <= metres && wanted(entity) }
      .sortedBy { (_, distance) -> distance }
      .map { (entity, _) -> entity }
  }

  private fun forget(id: Long, kind: VanishKind) {
    entities.remove(id)
    if (kind == VanishKind.DEATH) {
      if (killed.size > KILLED_REMEMBERED) {
        killed.clear()
      }
      killed.add(id)
    }
  }

  private companion object {
    const val KILLED_REMEMBERED = 500
  }
}
