package net.bestia.zone.prop.piece

import net.bestia.zone.aoi.AoiLayer
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticSync
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.movement.ecs.Ungrounded
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.structure.StructurePieceCatalogue
import net.bestia.zone.prop.piece.ecs.PromotedPiece
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/**
 * Makes one building piece an entity while somebody targets it, so a swing or a bolt at a wall runs the whole
 * battle path unchanged. The entity takes the piece's own id, which is what the client targets it by.
 * `PieceDemotionSystem` folds it back into its row once the fight stops. An area never promotes: see `PieceAreaHits`.
 */
@Service
class PiecePromotion(
  private val structures: PlayerStructureRegistry,
  private val catalogue: StructurePieceCatalogue,
  private val propKinds: PropKindRegistry,
  private val aoi: EntityAOIService,
) {

  fun isStandingPiece(pieceId: Long): Boolean {
    val entry = structures.of(pieceId) ?: return false

    return catalogue.isPiece(entry.kind) && !entry.isUnderConstruction
  }

  /** @return false for no standing piece, or one further than [reach] from [from] */
  fun promote(world: World, pieceId: EntityId, from: Vec3L, reach: Long): Boolean {
    if (world.isAlive(pieceId)) return true
    if (!isStandingPiece(pieceId)) return false

    val entry = structures.of(pieceId) ?: return false
    if (entry.position.distance(from) > reach) return false

    val maxHp = propKinds.of(entry.kind).maxHp
    val hp = (maxHp - entry.missingHp).coerceAtLeast(1)

    world.createEntity(pieceId) { id ->
      add(id, PropPose(entry.position, entry.yaw))
      add(id, Position.fromVec3(entry.position))
      // The piece stands where it was built, which may be a storey up.
      remove(id, Ungrounded::class)
      add(id, Health(current = hp, max = maxHp))
      add(id, CombatStats(CombatValues.OBJECT_BASELINE))
      add(id, PlayerStructureIdentity(entry.id, entry.ownerAccountId, entry.ownerMasterId))
      add(id, StaticSync)
      add(id, PromotedPiece(lastHp = hp))
    }
    aoi.setEntityPosition(pieceId, entry.position, AoiLayer.STATIC)

    return true
  }
}
