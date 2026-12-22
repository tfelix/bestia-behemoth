package net.bestia.zone.worldboss.ecs

import net.bestia.zone.ai.ecs.Leash
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.WithoutPassiveHealing
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.spawn.LevelRoll
import net.bestia.zone.spawn.SpawnCorruption
import net.bestia.zone.spawn.ecs.DenMember
import net.bestia.zone.spawn.ecs.NotRestocked
import net.bestia.zone.spawn.isCorrupted
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.mana.ManaTier
import net.bestia.zone.world.mana.ManaTiers
import net.bestia.zone.worldboss.WorldBossLairService
import net.bestia.zone.worldboss.WorldBossState
import org.springframework.stereotype.Component
import kotlin.math.roundToInt
import kotlin.random.Random

/** Puts the body of a world boss into the world, as hurt as the boss is. */
@Component
class WorldBossSpawner(
  private val spawner: BestiaEntitySpawner,
  private val bestias: BestiaCatalogue,
  private val lairs: WorldBossLairService,
  private val manaTiers: ManaTiers? = null,
  private val corruption: SpawnCorruption? = null,
) {

  fun spawn(world: World, state: WorldBossState, at: Vec3L, healthShare: Double): EntityId {
    val lair = lairs.lairOf(state.id)
    val home = lair?.position ?: Vec3L(state.lair.x, state.lair.y, at.z)

    val id = spawner.spawnMob(
      world,
      bestiaId = state.bestiaId,
      pos = at,
      den = lair?.let { DenMember(it.identity) },
      persistent = false,
      // The same boss has the same level every time it is seen.
      level = LevelRoll.roll(bestias.byId(state.bestiaId), Random(state.id)),
      manaTier = manaTiers?.tierAt(home) ?: ManaTier.CALM,
      corrupted = isCorrupted(corruption, home.x, home.y),
    )
    world.add(id, WorldBossBody(state.id))
    world.add(id, NotRestocked)
    world.add(id, WithoutPassiveHealing)
    world.add(id, Leash())
    // Spawned during a tick, it has its components only once the tick lets them in.
    world.defer { world.get(id, Health::class)?.let { it.current = (it.max * healthShare).roundToInt().coerceAtLeast(1) } }

    return id
  }

  companion object {
    val WRITES: ComponentClassSet =
      setOf(StatusEffects::class, Health::class, NotRestocked::class, WithoutPassiveHealing::class, Leash::class)
  }
}
