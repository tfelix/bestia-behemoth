package net.bestia.zone.atonement

import net.bestia.zone.cluster.CellLoader
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.cluster.OwnedCells
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.atonement.AtonementShrines
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.script.ecs.ScriptComponent
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkCoords
import org.springframework.stereotype.Service

/**
 * The world's Shrines of Atonement, as entities nothing can break. Not stored: every boot raises them again from
 * the world, so they follow the world they stand in.
 */
@Service
class ShrinesOfAtonement(
  private val worldService: WorldService,
  private val kinds: PropKindRegistry,
  private val statusEffects: StatusEffectService,
  private val ownedCells: OwnedCells,
) : CellLoader {

  /** Boot only. */
  fun raiseAll(world: World) {
    read(ownedCells.current()).into(world)
  }

  override fun read(cells: CellSet): Rehydration {
    return Rehydration { world -> raise(world, cells) }
  }

  private fun raise(world: World, cells: CellSet) {
    val generated = worldService.generated
    val config = generated.config
    val shrines = AtonementShrines.of(generated)

    for (shrine in shrines) {
      // A first guess from the heightfield; `ChunkStreamSystem.groundNewcomers` stands it on the dais.
      val ground = generated.base.heightAt(shrine.x, shrine.y)
      val at = Vec3L(
        x = (shrine.x / config.voxelSize).toLong(),
        y = (shrine.y / config.voxelSize).toLong(),
        z = ChunkCoords.standingZ(config, ground)
      )
      if (ownedCells.owns(at, cells)) raise(world, shrine.index, at)
    }

  }

  private fun raise(world: World, index: Int, at: Vec3L) {
    val maxHp = kinds.of(StaticEntityKind.ATONEMENT_SHRINE).maxHp

    world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, EntityVisual(VisualKind.STRUCTURE, StaticEntityKind.ATONEMENT_SHRINE.ordinal.toLong()))
      add(id, ShrineOfAtonement(index))
      add(id, ScriptComponent(checkNotNull(AtonementShrineScript::class.simpleName)))
      add(id, CombatStats(CombatValues.ofStructure(DEFENSE)))
      add(id, Health(maxHp, maxHp))
      statusEffects.applyEffect(this, id, StatusEffectId.INVULNERABLE, level = 1)
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    const val DEFENSE = 100
  }
}
