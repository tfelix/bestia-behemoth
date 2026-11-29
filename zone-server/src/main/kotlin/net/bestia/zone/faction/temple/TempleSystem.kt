package net.bestia.zone.faction.temple

import net.bestia.zone.battle.ecs.damage.PlayerDeathSystem
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.identity.ecs.FactionAffiliation
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.stronghold.ecs.EmpyriteSystem
import org.springframework.stereotype.Component

/**
 * Tells the siege when a temple is struck or razed, and writes its health now and then so a restart does not heal it.
 * In the death phase before the dead are removed, so a razed temple is seen before it is gone.
 */
@Component
class TempleSystem(
  private val siege: TempleSiege,
) : System {

  override val phase = Phase.DEATH
  override val before = setOf(PlayerDeathSystem::class)
  override val after = setOf(EmpyriteSystem::class)

  override val reads: ComponentClassSet =
    setOf(StandingTemple::class, Health::class, Dead::class, TakenDamage::class, Position::class) + FactionAffiliation.READS
  override val writes: ComponentClassSet = setOf(StandingTemple::class)

  private var sinceRecorded = 0f

  override fun update(world: World, deltaTime: Float) {
    sinceRecorded += deltaTime
    val record = sinceRecorded >= RECORD_SECONDS
    if (record) sinceRecorded = 0f

    world.query(StandingTemple::class, Health::class).each { id ->
      val temple = get<StandingTemple>()
      val health = get<Health>()

      if (world.has(id, Dead::class)) {
        val breaker = world.get(id, TakenDamage::class)?.mostRecentAttacker(LAST_BLOW_MS)
        // Deferred: the deed reaches the breaker's membership and rank, which this system does not own.
        world.defer { siege.razed(world, temple.siteStructureId, breaker) }
        return@each
      }

      if (health.current < temple.lastHp) {
        world.get(id, Position::class)?.toVec3L()?.let(siege::struck)
      }
      temple.lastHp = health.current
      if (record) siege.recordHp(temple.siteStructureId, health.current)
    }
  }

  private companion object {
    const val RECORD_SECONDS = 60f

    /** The blow that broke it came just before it fell. */
    const val LAST_BLOW_MS = 10_000L
  }
}
