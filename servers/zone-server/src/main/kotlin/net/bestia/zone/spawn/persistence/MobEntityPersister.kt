package net.bestia.zone.spawn.persistence

import net.bestia.zone.persistence.SnapshotEpochs
import net.bestia.zone.persistence.rowsToWrite
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.findAllByKindWithin
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.EntityPersister
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.persistence.EntitySnapshot
import net.bestia.zone.persistence.PersistedEntityDeletionQueue
import net.bestia.zone.spawn.ecs.DenIdentity
import net.bestia.zone.spawn.ecs.DenMember
import net.bestia.zone.persistence.PersistedComponent
import net.bestia.zone.persistence.PersistedEntity
import net.bestia.zone.persistence.PersistedEntityRepository
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import net.bestia.zone.ecs.core.modify
import net.bestia.zone.ecs.core.ComponentClassSet

/** Minimal mutable state of a world mob; static stats are re-derived from the bestia template on load. */
data class MobSnapshot(
  override val entityId: EntityId,
  val bestiaId: Long,
  val x: Long,
  val y: Long,
  val z: Long,
  val currentHp: Int,

  /** The level this individual was rolled at; rehydrating re-rolls nothing. */
  val level: Int,

  /**
   * Which den owns this creature, or null for one nothing owns - a `/spawn`ed mob, and every row written
   * before den ownership existed.
   *
   * Nullable **and** defaulted, both on purpose: the blob is free-form JSON and rows already in the table
   * have no `den` key at all, so the default covers Jackson's Kotlin module honouring constructor defaults
   * and the nullability covers it not.
   */
  val den: DenIdentity? = null,
) : EntitySnapshot

/**
 * Persists world mobs/NPCs (entities with a bestia [EntityVisual] but no [Account] — player bestias have
 * both) into the generic [PersistedEntity]/[PersistedComponent] blob tables, and rebuilds them on
 * startup through [BestiaEntitySpawner] (which re-derives Health/Speed/AI from the bestia catalog),
 * overlaying the persisted current HP.
 */
@Component
class MobEntityPersister(
  private val repository: PersistedEntityRepository,
  private val bestiaEntitySpawner: BestiaEntitySpawner,
  private val objectMapper: ObjectMapper,
  private val deletionQueue: PersistedEntityDeletionQueue,
  private val cells: WorldCells,
) : EntityPersister {

  override val kind = KIND
  override val loadsAtStartup = true

  override val reads: ComponentClassSet =
    setOf(EntityVisual::class, Account::class, Position::class, Health::class, DenMember::class, Level::class)

  override fun supports(world: World, id: EntityId): Boolean =
    world.get(id, EntityVisual::class)?.kind == VisualKind.BESTIA && !world.has(id, Account::class)

  override fun snapshot(world: World, id: EntityId): EntitySnapshot? {
    val visual = world.get(id, EntityVisual::class) ?: return null
    val pos = world.get(id, Position::class) ?: return null
    val hp = world.get(id, Health::class)
    val level = world.get(id, Level::class)?.level ?: return null
    return MobSnapshot(
      entityId = id,
      bestiaId = visual.id,
      x = pos.x, y = pos.y, z = pos.z,
      currentHp = hp?.current ?: NO_HP,
      level = level,
      // Carried, never interpreted. Which den this names, and whether that den still exists on this world,
      // is DenPackRestoreService's question - this persister knows only that it is part of a mob's state.
      den = world.get(id, DenMember::class)?.den,
    )
  }

  @Transactional
  override fun persist(snapshots: List<EntitySnapshot>, epochs: SnapshotEpochs) {
    if (snapshots.isEmpty()) return

    val rows = repository.rowsToWrite(kind, snapshots, epochs).map { (snap, row) ->
      row.updatedAt = Instant.now()
      row.cell = cellOf(snap as MobSnapshot)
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
      row.components.firstOrNull()?.data?.let { objectMapper.readValue<MobSnapshot>(it) }
    }

    return Rehydration { world ->
      saved.forEach { rehydrate(world, it) }
      epochs.resumeIn(world)
      LOG.info { "Rehydrated ${saved.size} persisted mob entities" }
    }
  }

  private fun rehydrate(world: World, snap: MobSnapshot) {
    // Den packs are no longer saved. One saved before that comes back this once, and its row goes.
    val fromDen = snap.den != null
    if (fromDen) deletionQueue.enqueue(snap.entityId)

    bestiaEntitySpawner.spawnMob(
      world = world,
      bestiaId = snap.bestiaId,
      pos = Vec3L(snap.x, snap.y, snap.z),
      entityId = snap.entityId,
      den = snap.den?.let(::DenMember),
      persistent = !fromDen,
      level = snap.level,
    )
    if (snap.currentHp != NO_HP) {
      world.modify(snap.entityId) { id ->
        get(id, Health::class)?.let {
          it.current = snap.currentHp // the setter marks Health dirty itself
        }
      }
    }
  }

  private fun cellOf(saved: MobSnapshot): Int {
    return cells.of(Vec3L(saved.x, saved.y, saved.z))
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
    const val KIND = "mob"
    private const val NO_HP = -1
  }
}
