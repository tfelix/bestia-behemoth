package net.bestia.zone.worldboss

import net.bestia.zone.battle.ecs.damage.PlayerDeathSystem
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.spawn.ecs.DeathSystem
import net.bestia.zone.worldboss.ecs.WorldBossBody
import org.springframework.stereotype.Component as SpringComponent

/** Notices the death of a world boss before [DeathSystem] destroys its body. */
@SpringComponent
class WorldBossSlainSystem(private val defeats: WorldBossDefeats) : System {

  override val phase = Phase.DEATH
  override val after = setOf(PlayerDeathSystem::class)
  override val before = setOf(DeathSystem::class)

  override val reads: ComponentClassSet =
    setOf(Dead::class, WorldBossBody::class, TakenDamage::class) + WorldBossFates.READS

  override fun update(world: World, deltaTime: Float) {
    world.query(Dead::class, WorldBossBody::class).each { id ->
      val bossId = get<WorldBossBody>().bossId
      val damage = world.get(id, TakenDamage::class)
      val slayer = damage?.topAccount(world)

      if (slayer == null) defeats.byNobody(bossId) else defeats.byPlayers(world, bossId, slayer, by = damage.topSource())
    }
  }
}
