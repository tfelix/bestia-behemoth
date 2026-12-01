package net.bestia.zone.faction.temple

import net.bestia.zone.battle.ecs.damage.PlayerDeathSystem
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.honor.BuildingDamageHonorSystem
import net.bestia.zone.honor.FactionRivalry
import net.bestia.zone.identity.ecs.FactionAffiliation
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.stronghold.ecs.EmpyriteSystem
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Tells the siege when a rival Order strikes a temple or when it is razed, and writes its health now and then so a
 * restart does not heal it.
 * In the death phase before the dead are removed, so a razed temple is seen before it is gone.
 */
@Component
class TempleSystem(
  private val siege: TempleSiege,
  private val rivalry: FactionRivalry,
) : System {

  override val phase = Phase.DEATH
  override val before = setOf(PlayerDeathSystem::class, BuildingDamageHonorSystem::class)
  override val after = setOf(EmpyriteSystem::class)

  override val reads: ComponentClassSet =
    setOf(StandingTemple::class, Health::class, Dead::class, TakenDamage::class, Position::class, FactionOwned::class) +
      FactionAffiliation.READS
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

      if (health.current < temple.lastHp && isStruckByRival(world, id)) {
        world.get(id, Position::class)?.toVec3L()?.let(siege::struck)
      }
      temple.lastHp = health.current
      if (record) siege.recordHp(temple.siteStructureId, health.current)
    }
  }

  /** A monster or an unsworn passer-by opens no war zone; only the Orders fight there. */
  private fun isStruckByRival(world: World, templeId: EntityId): Boolean {
    val order = world.get(templeId, FactionOwned::class)?.faction ?: return false
    val attacker = world.get(templeId, TakenDamage::class)?.mostRecentAttacker(STRIKE_MS) ?: return false
    val attackerOrder = FactionAffiliation.factionOf(world, attacker) ?: return false

    return rivalry.opposes(attackerOrder, order)
  }

  private companion object {
    const val RECORD_SECONDS = 60f

    /** The hit that lowered the health landed this tick; a few seconds cover a slow tick. */
    const val STRIKE_MS = 5_000L

    /** The blow that broke it came just before it fell. */
    const val LAST_BLOW_MS = 10_000L
  }
}
