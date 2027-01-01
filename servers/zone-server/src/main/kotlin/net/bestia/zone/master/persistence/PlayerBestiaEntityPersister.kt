package net.bestia.zone.master.persistence

import net.bestia.zone.persistence.SnapshotEpochs
import net.bestia.zone.persistence.Rehydration
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.account.persistence.PlayerBestiaRepository
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.battle.ecs.exp.Exp
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.EntityPersister
import net.bestia.zone.persistence.EntitySnapshot
import net.bestia.zone.account.SavePointService
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.travel.Journey
import net.bestia.zone.travel.StoredJourney
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Writes where a player bestia stands, its level and its EXP back to its `player_bestia` row. The live entity does
 * not survive a restart; the row does.
 */
@Component
class PlayerBestiaEntityPersister(
  private val playerBestiaRepository: PlayerBestiaRepository,
  private val savePointService: SavePointService,
) : EntityPersister {

  data class Snapshot(
    override val entityId: EntityId,
    val masterId: Long,
    val playerBestiaId: PlayerBestiaId,
    val position: Vec3L,
    val level: Int,
    val exp: Int,
    val died: Boolean,
    val journey: String?,
  ) : EntitySnapshot {

    /** The master's key, so selecting the master waits for this write before it reads the row. */
    override val writeKey: Any
      get() {
        return masterId
      }
  }

  override val kind = "player-bestia"
  override val loadsAtStartup = false

  override val reads: ComponentClassSet =
    setOf(OwnedBestia::class, Position::class, Level::class, Exp::class, Dead::class, Journey::class)

  override fun supports(world: World, id: EntityId): Boolean {
    return world.has(id, OwnedBestia::class)
  }

  override fun snapshot(world: World, id: EntityId): EntitySnapshot? {
    val owner = world.get(id, OwnedBestia::class) ?: return null
    val position = world.get(id, Position::class) ?: return null

    return Snapshot(
      entityId = id,
      masterId = owner.masterId,
      playerBestiaId = owner.playerBestiaId,
      position = position.toVec3L(),
      level = world.get(id, Level::class)?.level ?: 1,
      exp = world.get(id, Exp::class)?.value ?: 0,
      died = world.has(id, Dead::class),
      journey = world.get(id, Journey::class)?.let { StoredJourney.of(it) }?.encode(),
    )
  }

  @Transactional
  override fun persist(snapshots: List<EntitySnapshot>, epochs: SnapshotEpochs) {
    for (snapshot in snapshots) {
      val snap = snapshot as Snapshot
      val playerBestia = playerBestiaRepository.findByIdForUpdate(snap.playerBestiaId)
      if (playerBestia == null) {
        LOG.debug { "Player bestia ${snap.playerBestiaId} was deleted, not persisting it" }
        continue
      }
      val epoch = epochs.of(snap.entityId)
      if (playerBestia.handoverEpoch > epoch) {
        LOG.warn { "Not saving player bestia ${snap.playerBestiaId} at epoch $epoch: another node saved it at ${playerBestia.handoverEpoch}" }
        continue
      }
      playerBestia.handoverEpoch = epoch

      // A respawn brings it back alive, so it must not come back where it was killed.
      playerBestia.position = if (snap.died) {
        savePointService.forPlayerBestia(snap.playerBestiaId)
      } else {
        snap.position
      }
      playerBestia.level = snap.level
      playerBestia.exp = snap.exp
      playerBestia.journey = if (snap.died) null else snap.journey
      playerBestia.persistedAtEpochMs = System.currentTimeMillis()
      playerBestiaRepository.save(playerBestia)
    }
  }

  /** Player bestias are spawned by `PlayerBestiaSpawnBootRunner`, which needs the spawner's AI and stats. */
  override fun load(world: World, cells: CellSet) = Unit

  override fun read(cells: CellSet): Rehydration {
    return Rehydration.NOTHING
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
