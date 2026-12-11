package net.bestia.zone.boot

import net.bestia.zone.battle.persistence.StatusEffectPersistenceService
import net.bestia.zone.cluster.CellLoadStage
import net.bestia.zone.cluster.CellLoader
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.Rehydration
import org.springframework.stereotype.Component

/** Puts the saved status effects back onto the entities that came in with their cell. */
@Component
class StatusEffectCellLoad(
  private val effects: StatusEffectPersistenceService,
  private val ownedCells: OwnedCells,
) : CellLoader {

  override val stage = CellLoadStage.AFTER_ENTITIES

  /** Reads every stored effect: which entities stand in the cells is only known once they are in the world. */
  override fun read(cells: CellSet): Rehydration {
    val stored = effects.loadAll()

    return Rehydration { world ->
      for ((entityId, saved) in stored) {
        val at = world.get(entityId, Position::class)?.toVec3L() ?: continue
        // An entity of a player never left with the cell, so it still carries its effects.
        if (world.has(entityId, Account::class) || !ownedCells.owns(at, cells)) continue

        effects.attach(world, entityId, saved)
      }
    }
  }
}
