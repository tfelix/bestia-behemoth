package net.bestia.zone.worldboss

import net.bestia.zone.battle.damage.KnownBanes
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.fact.ecs.KnownFacts
import net.bestia.zone.identity.ecs.Master
import org.springframework.stereotype.Component

/**
 * Turns the banes a master learned into what a blow reads: the battle code cannot see what a master knows, so this
 * copies it onto [KnownBanes]. A few seconds late at most, which a fight with a world boss never notices.
 */
@Component
class KnownBanesSystem(private val monsters: WorldBossMonsters) : System {

  override val phase = Phase.UPKEEP
  override val schedule: Schedule = Schedule.EverySeconds(SECONDS)

  override val reads: ComponentClassSet = setOf(Master::class, KnownFacts::class)
  override val writes: ComponentClassSet = setOf(KnownBanes::class)

  override fun update(world: World, deltaTime: Float) {
    val bosses = monsters.all()
    if (bosses.isEmpty()) return

    world.query(Master::class, KnownFacts::class).each { id ->
      val facts = get<KnownFacts>()
      val known = bosses.filterValues { facts.knows(BossBanes.baneOf(it)) }.keys
      if (known.isEmpty() && !world.has(id, KnownBanes::class)) return@each
      if (world.get(id, KnownBanes::class)?.species != known) world.add(id, KnownBanes(known))
    }
  }

  private companion object {
    const val SECONDS = 5f
  }
}
