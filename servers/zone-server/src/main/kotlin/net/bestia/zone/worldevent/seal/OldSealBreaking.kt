package net.bestia.zone.worldevent.seal

import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.entity.ecs.WorldObjectIdentity
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.prop.PropRemoval
import net.bestia.zone.prop.WorldObjectResidencyService
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.worldboss.WorldBossFates
import net.bestia.zone.worldboss.WorldTremors
import net.bestia.zone.worldevent.creature.EventOrderHandler
import net.bestia.zone.worldevent.rift.SealStoneShattering
import org.springframework.stereotype.Component

/**
 * Breaks an old seal nobody reinforced, on the node that simulates it: a crystal frees the world boss it holds, a
 * seal stone spills its mana.
 */
@Component
class OldSealBreaking(
  private val seals: OldSeals,
  private val residency: WorldObjectResidencyService,
  private val removal: PropRemoval,
  private val spawner: BestiaEntitySpawner,
  private val shattering: SealStoneShattering,
  private val worldService: WorldService,
  private val tremors: WorldTremors,
  private val fates: WorldBossFates,
) : EventOrderHandler<OldSealBreaking.Break> {

  class Break(val subjectId: Long)

  override val takes = Break::class

  override fun carryOut(world: World, creature: EntityId?, order: Break) {
    when (val seal = seals.of(order.subjectId)) {
      is OldSeal.Crystal -> freeBoss(world, seal)
      is OldSeal.Stone -> shattering.shatter(world, seal.stone)
      null -> Unit
    }
  }

  /** A crystal someone can see dies like one struck down, which frees the boss; one nobody can see goes unseen. */
  private fun freeBoss(world: World, crystal: OldSeal.Crystal) {
    val standing = residentIn(world, crystal.at).firstOrNull { world.get(it, WorldObjectIdentity::class)?.propId == crystal.propId }
    if (standing != null) {
      world.add(standing, Dead())
      return
    }
    removal.removedUnseen(crystal.propId, StaticEntityKind.FIXTURE_SEAL_CRYSTAL, PropRemoval.Cause.GONE_FOR_GOOD)
    spawner.spawnMob(world, crystal.bossId, crystal.at, persistent = true)
    tremors.feel(world, crystal.at)
    fates.freed(crystal.bossId)
  }

  private fun residentIn(world: World, at: Vec3L): List<Long> {
    val size = worldService.config.chunkSize.toLong()
    return residency.entitiesIn(Math.floorDiv(at.x, size).toInt(), Math.floorDiv(at.y, size).toInt()).toList()
  }
}
