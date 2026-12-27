package net.bestia.zone.item.persistence

import net.bestia.zone.persistence.SnapshotEpochs
import net.bestia.zone.persistence.rowsToWrite
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.findAllByKindWithin
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.item.ecs.GroundItemDecay
import net.bestia.zone.item.ecs.GroundItemIntegrity
import net.bestia.zone.item.ecs.GroundItemStack
import net.bestia.zone.item.ecs.ItemEnchantments
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.EntityPersister
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.persistence.EntitySnapshot
import net.bestia.zone.persistence.PersistedEntity
import net.bestia.zone.persistence.PersistedEntityRepository
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import net.bestia.zone.ecs.core.ComponentClassSet

/**
 * Persists dropped/ground item entities (those carrying a [GroundItemStack]) into the generic blob
 * tables and rebuilds them on startup via [LootItemEntitySpawner].
 */
@Component
class LootItemEntityPersister(
  private val repository: PersistedEntityRepository,
  private val lootItemEntitySpawner: LootItemEntitySpawner,
  private val objectMapper: ObjectMapper,
  private val cells: WorldCells,
) : EntityPersister {

  override val kind = KIND
  override val loadsAtStartup = true

  override val reads: ComponentClassSet =
    setOf(
      GroundItemStack::class, EntityVisual::class, Position::class, GroundItemDecay::class, GroundItemIntegrity::class,
      ItemEnchantments::class,
    )

  override fun supports(world: World, id: EntityId): Boolean =
    world.has(id, GroundItemStack::class)

  override fun snapshot(world: World, id: EntityId): EntitySnapshot? {
    val stack = world.get(id, GroundItemStack::class) ?: return null
    val pos = world.get(id, Position::class) ?: return null
    val enchanted = world.get(id, ItemEnchantments::class)

    return LootSnapshot(
      entityId = id,
      itemId = stack.itemId,
      amount = stack.amount,
      uniqueId = stack.uniqueId,
      x = pos.x, y = pos.y, z = pos.z,
      despawnAt = world.get(id, GroundItemDecay::class)?.despawnAt,
      integrityLost = world.get(id, GroundItemIntegrity::class)?.lost ?: 0,
      provenance = stack.provenance,
      roll = stack.roll,
      enchantments = enchanted?.enchantments.orEmpty(),
      enchantedSince = enchanted?.since,
      heldWeight = stack.heldWeight,
      itemLevel = world.get(id, EntityVisual::class)?.itemLevel,
    )
  }

  @Transactional
  override fun persist(snapshots: List<EntitySnapshot>, epochs: SnapshotEpochs) {
    if (snapshots.isEmpty()) return

    val rows = repository.rowsToWrite(kind, snapshots, epochs).map { (snap, row) ->
      row.updatedAt = Instant.now()
      row.cell = cellOf(snap as LootSnapshot)
      row.writeComponent(kind, objectMapper.writeValueAsString(snap))
      row
    }
    repository.saveAll(rows)
  }

  @Transactional(readOnly = true)
  override fun load(world: World, cells: CellSet) {
    read(cells).into(world)
  }

  @Transactional(readOnly = true)
  override fun read(cells: CellSet): Rehydration {
    val rows = repository.findAllByKindWithin(kind, cells)
    val epochs = SnapshotEpochs.storedIn(rows)
    val saved = rows.mapNotNull { row ->
      row.components.firstOrNull()?.data?.let { objectMapper.readValue<LootSnapshot>(it) }
    }

    return Rehydration { world ->
      saved.forEach { rehydrate(world, it) }
      epochs.resumeIn(world)
      LOG.info { "Rehydrated ${saved.size} persisted ground item entities" }
    }
  }

  private fun rehydrate(world: World, snap: LootSnapshot) {
    lootItemEntitySpawner.spawnLootItem(
      world = world,
      itemId = snap.itemId,
      amount = snap.amount,
      pos = Vec3L(snap.x, snap.y, snap.z),
      uniqueId = snap.uniqueId,
      entityId = snap.entityId,
      despawnAt = snap.despawnAt,
      integrityLost = snap.integrityLost,
      provenance = snap.provenance,
      roll = snap.roll,
      enchantments = snap.enchantments,
      enchantedSince = snap.enchantedSince,
      heldWeight = snap.heldWeight,
      itemLevel = snap.itemLevel,
    )
  }

  private fun cellOf(saved: LootSnapshot): Int {
    return cells.of(Vec3L(saved.x, saved.y, saved.z))
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
    const val KIND = "loot"
  }
}
