package net.bestia.zone.faction.advantage

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectDefinitionRegistry
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.StatusEffectScriptRegistry
import net.bestia.zone.boot.StatusEffectImporterBootRunner
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class AdvantageSystemTest {

  private val config = FactionConfig()
  private val statusEffects = StatusEffectService(
    StatusEffectDefinitionRegistry().also { StatusEffectImporterBootRunner(it).run() },
    StatusEffectScriptRegistry(listOf(ChaosAdvantage(config), EternityAdvantage(config), CircleAdvantage(config))),
  )
  private var points = mapOf(Faction.CHAOS to 80, Faction.ETERNITY to 0)
  private val advantages = mockk<FactionAdvantages> { every { pointsOf(any()) } answers { points[firstArg()] ?: 0 } }
  private val world = testWorld(systems = listOf(AdvantageSystem(advantages, statusEffects)))

  @Test
  fun `a member carries its Order's Advantage at the Order's points, an Order without points gives none`() {
    val chaos = member(Faction.CHAOS)
    val eternity = member(Faction.ETERNITY)
    val unsworn = member(null)

    world.tick(10f)

    assertEquals(mapOf(StatusEffectId.CHAOS_ADVANTAGE to 80), advantagesOf(chaos))
    assertEquals(emptyMap(), advantagesOf(eternity))
    assertEquals(emptyMap(), advantagesOf(unsworn))
  }

  @Test
  fun `leaving the Order ends its Advantage`() {
    val master = member(Faction.CHAOS)
    world.tick(10f)

    world.add(master, FactionMembership())
    world.tick(10f)

    assertEquals(emptyMap(), advantagesOf(master))
  }

  private fun member(faction: Faction?): EntityId {
    return world.createEntity { id ->
      add(id, StatusEffects())
      add(id, FactionMembership(faction))
    }
  }

  private fun advantagesOf(master: EntityId): Map<StatusEffectId, Int> {
    val ids = setOf(StatusEffectId.CHAOS_ADVANTAGE, StatusEffectId.ETERNITY_ADVANTAGE, StatusEffectId.CIRCLE_ADVANTAGE)
    return world.get(master, StatusEffects::class)!!.activeEffects
      .mapNotNull { effect -> ids.firstOrNull { it.id == effect.definitionId }?.let { it to effect.level } }
      .toMap()
  }
}
