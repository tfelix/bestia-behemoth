package net.bestia.zone.prop.piece.ecs

import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.piece.PieceStream
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component as SpringComponent

/**
 * Writes a promoted piece's health back to its row as it changes, and turns the piece back into plain chunk data
 * once nothing has touched it for [IDLE_SECONDS]. A dead piece is left to `PlayerStructureDeathSystem`.
 */
@SpringComponent
class PieceDemotionSystem(
  private val structures: PlayerStructureRegistry,
  private val stream: PieceStream,
  private val aoi: EntityAOIService,
) : System {
  override val phase = Phase.UPKEEP

  override val reads: ComponentClassSet = setOf(PromotedPiece::class, Health::class, Dead::class)
  override val writes: ComponentClassSet = setOf(PromotedPiece::class)

  override fun update(world: World, deltaTime: Float) {
    var idle: MutableList<EntityId>? = null

    world.query(PromotedPiece::class, Health::class).each { id ->
      if (world.has(id, Dead::class)) return@each

      val promoted = get<PromotedPiece>()
      val health = get<Health>()
      if (health.current != promoted.lastHp) {
        promoted.lastHp = health.current
        promoted.idleSeconds = 0f
        writeBack(id, health)
        return@each
      }

      promoted.idleSeconds += deltaTime
      if (promoted.idleSeconds >= IDLE_SECONDS) {
        (idle ?: mutableListOf<EntityId>().also { idle = it }).add(id)
      }
    }

    idle?.forEach { id ->
      aoi.removeEntityPosition(id)
      world.destroy(id)
    }
  }

  private fun writeBack(pieceId: Long, health: Health) {
    val entry = structures.of(pieceId) ?: return
    structures.setWear(pieceId, health.max - health.current, entry.repairStockHp)
    structures.of(pieceId)?.let { stream.damaged(it, dealt = 0) }
  }

  private companion object {
    const val IDLE_SECONDS = 10f
  }
}
