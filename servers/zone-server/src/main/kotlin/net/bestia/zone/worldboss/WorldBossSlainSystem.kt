package net.bestia.zone.worldboss

import net.bestia.zone.battle.ecs.damage.PlayerDeathSystem
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.spawn.ecs.DeathSystem
import net.bestia.zone.spawn.ecs.DenMember
import net.bestia.zone.spawn.ecs.Spawner
import org.springframework.stereotype.Component as SpringComponent

/** Notices a world boss that players killed, in its lair or freed from its seal, before [DeathSystem] destroys its body. */
@SpringComponent
class WorldBossSlainSystem(
  private val lairs: WorldBossLairService,
  private val freed: FreedWorldBosses,
  private val fates: WorldBossFates,
) : System {

  override val phase = Phase.DEATH
  override val after = setOf(PlayerDeathSystem::class)
  override val before = setOf(DeathSystem::class)

  override val reads: ComponentClassSet =
    setOf(Dead::class, DenMember::class, TakenDamage::class) + WorldBossFates.READS + FreedWorldBosses.READS

  // The lair's den is destroyed.
  override val writes: ComponentClassSet = setOf(Spawner::class)

  override fun update(world: World, deltaTime: Float) {
    world.query(Dead::class, DenMember::class).each { id ->
      val lair = get<DenMember>().den.featureId
      if (!lairs.isLair(lair)) return@each

      val damage = world.get(id, TakenDamage::class) ?: return@each
      val slayer = damage.topAccount(world) ?: return@each
      lairs.defeatedByPlayers(world, lair, slayer, by = damage.topSource())
    }

    // A boss a broken seal let out has no den, so it is known by its species. Only players end it for good.
    world.query(Dead::class, TakenDamage::class).each { id ->
      if (!freed.isFreed(world, id)) return@each
      val damage = get<TakenDamage>()
      if (damage.topAccount(world) == null) return@each

      fates.defeated(world, world.get(id, EntityVisual::class)!!.id, damage.topSource(), caught = false)
    }
  }
}
