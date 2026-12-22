package net.bestia.zone.worldboss

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.entity.ecs.WorldObjectIdentity
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PropDeathDivergenceSystem
import org.springframework.stereotype.Component as SpringComponent

/**
 * Wakes the world boss bound in a seal crystal when the crystal breaks. The boss rises where the crystal stood.
 *
 * Once per world: the crystal is a terminal prop, so its divergence keeps it broken. The boss makes its lair here and
 * is remembered like one that always had a lair, see [FreedWorldBosses].
 *
 * Before [PropDeathDivergenceSystem], which removes the broken crystal.
 */
@SpringComponent
class WorldBossSealSystem(
  private val seals: WorldBossSealService,
  private val freed: FreedWorldBosses,
  private val tremors: WorldTremors,
  private val fates: WorldBossFates,
) : System {

  override val phase = Phase.DEATH
  override val before = setOf(PropDeathDivergenceSystem::class)

  override val reads: ComponentClassSet =
    setOf(Dead::class, WorldObjectIdentity::class, StaticVisual::class, Position::class, Master::class, Account::class)

  override fun update(world: World, deltaTime: Float) {
    world.query(Dead::class, WorldObjectIdentity::class, StaticVisual::class).each { id ->
      if (get<StaticVisual>().kind != StaticEntityKind.FIXTURE_SEAL_CRYSTAL) return@each

      val propId = get<WorldObjectIdentity>().propId
      val boss = seals.bossOf(propId) ?: return@each
      val at = world.get(id, Position::class)?.toVec3L() ?: return@each

      freed.free(boss, at)
      tremors.feel(world, at)
      fates.freed(boss)
      LOG.info { "Seal crystal $propId broke at $at; world boss $boss is awake" }
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
