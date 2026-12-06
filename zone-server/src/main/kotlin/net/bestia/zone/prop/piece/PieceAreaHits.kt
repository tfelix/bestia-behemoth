package net.bestia.zone.prop.piece

import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.ecs.effects.AreaEffect
import net.bestia.zone.battle.ecs.effects.AreaPieceStrikes
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.HarmShield
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.structure.StructurePieceCatalogue
import net.bestia.zone.structure.StructureRasterizer
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service
import kotlin.math.abs

/**
 * Finds the building pieces an area effect's tick strikes and queues the hits on [PieceDamage], without making any of
 * them an entity: a fireball on a house would otherwise mint one per wall, floor and stair.
 *
 * A piece is struck when one of its cells is in the area and in sight of the strike's centre, so the room behind a
 * wall is spared. A piece that is already an entity is struck the ordinary way, through the interest index.
 */
@Service
class PieceAreaHits(
  private val structures: PlayerStructureRegistry,
  private val catalogue: StructurePieceCatalogue,
  private val damage: PieceDamage,
  private val lineOfSight: LineOfSightService,
  private val worldService: WorldService,
) : AreaPieceStrikes {

  override val reads: ComponentClassSet = setOf(StatusEffects::class)

  override fun strike(world: World, effect: AreaEffect, origin: Vec3L, radius: Long) {
    if (!isPlainHarm(effect)) return
    if (world.get(effect.casterId, StatusEffects::class)?.hasShield(HarmShield.PLAYERS) == true) return

    val chunkSize = worldService.config.chunkSize.toLong()
    var struck = 0

    val reach = radius + REACH_PAST_ORIGIN
    for (chunkX in Math.floorDiv(origin.x - reach, chunkSize)..Math.floorDiv(origin.x + reach, chunkSize)) {
      for (chunkY in Math.floorDiv(origin.y - reach, chunkSize)..Math.floorDiv(origin.y + reach, chunkSize)) {
        for (entry in structures.`in`(chunkX.toInt(), chunkY.toInt())) {
          if (struck >= MAX_PIECES_PER_STRIKE) return
          if (!isTarget(world, effect, entry)) continue
          if (!isInSight(effect, entry, origin, radius)) continue

          damage.queue(entry.id, effect.damagePerTick, effect.casterId, effect.casterAccountId)
          struck++
        }
      }
    }
  }

  /** Only an area that harms anything it covers; a ward, a heal, or one limited to the undead passes pieces by. */
  private fun isPlainHarm(effect: AreaEffect): Boolean {
    if (effect.damagePerTick <= 0) return false
    val mechanics = effect.mechanics

    return mechanics.foeKinds.isEmpty() && mechanics.foeElements.isEmpty() &&
        mechanics.affectsKinds.isEmpty() && mechanics.affectsElements.isEmpty()
  }

  private fun isTarget(world: World, effect: AreaEffect, entry: StructureEntry): Boolean {
    if (!catalogue.isPiece(entry.kind) || entry.isUnderConstruction) return false
    if (world.isAlive(entry.id)) return false

    return effect.casterAccountId == null || effect.casterAccountId != entry.ownerAccountId
  }

  private fun isInSight(effect: AreaEffect, entry: StructureEntry, origin: Vec3L, radius: Long): Boolean {
    val cells = StructureRasterizer.rasterize(
      catalogue.of(entry.kind), entry.position, StructureRasterizer.quarterTurnsOf(entry.yaw)
    )

    return cells.any { cell ->
      abs(cell.x - origin.x) <= radius && abs(cell.y - origin.y) <= radius && abs(cell.z - origin.z) <= radius &&
          effect.footprint?.covers(cell.x, cell.y) != false &&
          lineOfSight.hasLineOfSight(origin.x, origin.y, origin.z, cell.x, cell.y, cell.z)
    }
  }

  private companion object {
    /** The longest piece reaches this far from its origin, so a piece whose origin is outside the area still counts. */
    const val REACH_PAST_ORIGIN = 6L

    /** A blast over a whole house still costs a bounded number of sight rays per tick. */
    const val MAX_PIECES_PER_STRIKE = 24
  }
}
