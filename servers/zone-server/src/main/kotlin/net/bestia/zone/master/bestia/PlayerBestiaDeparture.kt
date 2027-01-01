package net.bestia.zone.master.bestia

import net.bestia.zone.battle.persistence.StatusEffectPersistenceService
import net.bestia.zone.battle.persistence.StatusEffectsSnapshot
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.master.persistence.PlayerBestiaEntityPersister
import net.bestia.zone.persistence.EntityEpoch
import net.bestia.zone.persistence.EntitySnapshot
import net.bestia.zone.persistence.SnapshotEpochs
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.stereotype.Component

/**
 * Takes a player bestia out of the world while its row lives on, for storage or another owner. Its last state is
 * written before anything else, because everybody who shows it or brings it back reads the row.
 */
@Component
class PlayerBestiaDeparture(
  private val world: WorldView,
  private val persister: PlayerBestiaEntityPersister,
  private val statusEffects: StatusEffectPersistenceService,
  private val connections: ConnectionInfoService,
) {

  private class LastState(val snapshot: EntitySnapshot?, val effects: StatusEffectsSnapshot?, val epoch: Long)

  /** Off the tick: it writes to the database. */
  fun leave(accountId: AccountId, masterId: Long, playerBestiaId: PlayerBestiaId, entityId: EntityId) {
    // One scope for both, so nothing it gains in between is lost.
    val last = world.modify(entityId) { id ->
      val state = LastState(persister.snapshot(this, id), statusEffects.snapshot(this, id), EntityEpoch.of(this, id))
      destroy(id)
      state
    }
    connections.unregisterPlayerBestiaEntity(accountId, masterId, playerBestiaId)

    last?.snapshot?.let { persister.persist(listOf(it), SnapshotEpochs(mapOf(entityId to last.epoch))) }
    statusEffects.persist(listOf(last?.effects ?: StatusEffectsSnapshot(entityId, emptyList())))
  }
}
