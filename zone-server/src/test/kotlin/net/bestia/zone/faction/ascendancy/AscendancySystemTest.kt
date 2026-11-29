package net.bestia.zone.faction.ascendancy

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
import net.bestia.zone.faction.covenant.CovenantStanding
import net.bestia.zone.faction.influence.FactionInfluence
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class AscendancySystemTest {

  private val config = FactionConfig()
  private val statusEffects = StatusEffectService(
    StatusEffectDefinitionRegistry().also { StatusEffectImporterBootRunner(it).run() },
    StatusEffectScriptRegistry(listOf(ChaosAscendancy(config), EternityAscendancy(config), CircleAscendancy(config))),
  )

  /** Eternity holds the land west of x = 0, Chaos the land east of it. */
  private val influence = mockk<FactionInfluence> {
    every { dominantAt(any(), any()) } answers { if (firstArg<Long>() < 0) Faction.ETERNITY else Faction.CHAOS }
  }
  private val covenant = mockk<CovenantStanding> { every { isGloballyAscendant(any()) } returns false }
  private val world = testWorld(systems = listOf(AscendancySystem(influence, covenant, statusEffects)))

  @Test
  fun `a member in a province its Order dominates has the Order's Ascendancy`() {
    val master = master(Faction.ETERNITY, at = WEST)

    world.tick(5f)

    assertEquals(setOf(StatusEffectId.ETERNITY_ASCENDANCY), ascendanciesOf(master))
  }

  @Test
  fun `a member in a rival's province has none`() {
    val master = master(Faction.ETERNITY, at = EAST)

    world.tick(5f)

    assertEquals(emptySet(), ascendanciesOf(master))
  }

  @Test
  fun `leaving the province takes the Ascendancy away`() {
    val master = master(Faction.CHAOS, at = EAST)
    world.tick(5f)

    world.get(master, Position::class)!!.x = WEST.x
    world.tick(5f)

    assertEquals(emptySet(), ascendanciesOf(master))
  }

  @Test
  fun `an Order that met its Covenant has its Ascendancy in a rival's province too`() {
    every { covenant.isGloballyAscendant(Faction.ETERNITY) } returns true
    val master = master(Faction.ETERNITY, at = EAST)

    world.tick(5f)

    assertEquals(setOf(StatusEffectId.ETERNITY_ASCENDANCY), ascendanciesOf(master))
  }

  @Test
  fun `an unsworn master has none`() {
    val master = master(faction = null, at = EAST)

    world.tick(5f)

    assertEquals(emptySet(), ascendanciesOf(master))
  }

  private fun master(faction: Faction?, at: Vec3L): EntityId {
    return world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, StatusEffects())
      add(id, FactionMembership(faction))
    }
  }

  private fun ascendanciesOf(master: EntityId): Set<StatusEffectId> {
    val effects = world.get(master, StatusEffects::class)!!
    val ascendancies = setOf(StatusEffectId.CHAOS_ASCENDANCY, StatusEffectId.ETERNITY_ASCENDANCY, StatusEffectId.CIRCLE_ASCENDANCY)

    return ascendancies.filter { effects.hasEffect(it.id) }.toSet()
  }

  private companion object {
    val WEST = Vec3L(-50, 10, 0)
    val EAST = Vec3L(50, 10, 0)
  }
}
