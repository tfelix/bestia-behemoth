package net.bestia.zone.spawn

import net.bestia.zone.battle.status.CombatValuesPool
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import net.bestia.zone.ai.domain.bestia.SkillAttack
import net.bestia.zone.ai.profile.AiProfile
import net.bestia.zone.ai.ecs.AiAgentFactory
import net.bestia.zone.ai.profile.AiProfileRegistry
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.skill.persistence.SkillMechanics
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.navigation.profile.MovementProfileRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.bestia.persistence.BestiaRepository
import net.bestia.zone.bestia.persistence.BestiaSkillRepository
import net.bestia.zone.bestia.persistence.LearnedSkill

/** A wild bestia can only cast the attack skills its AI profile lists if it knows them. */
class BestiaEntitySpawnerLearnsetTest {

  private val bestiaRepository = mockk<BestiaRepository>()
  private val bestiaSkillRepository = mockk<BestiaSkillRepository>()

  /** Real, so the level cut is the catalogue's own rather than whatever a stub was told to return. */
  private val catalogue = BestiaCatalogue(bestiaRepository, bestiaSkillRepository)

  private val sut = BestiaEntitySpawner(
    bestiaCatalogue = catalogue,
    aiProfileRegistry = mockk<AiProfileRegistry>(relaxed = true),
    aiAgentFactory = mockk<AiAgentFactory>(relaxed = true),
    movementProfileRegistry = MovementProfileRegistry().apply { load() },
    statusEffectService = mockk(relaxed = true),
    combatValuesPool = CombatValuesPool()
  )

  init {
    every { bestiaRepository.findAll() } returns listOf(
      Bestia(id = 1L, identifier = "blob", levelMin = 3, levelMax = 3, experienceReward = 5, health = 10, mana = 8)
    )
  }

  @Test
  fun `a mob knows the skills its species learns up to its level`() {
    every { bestiaSkillRepository.findAllLearned() } returns listOf(LearnedSkill(1, EMBER, 3), LearnedSkill(1, LATER, 4))

    val world = testWorld()

    val id = sut.spawnMob(world, bestiaId = 1L, pos = Vec3L(0, 0, 0))
    val known = world.get(id, KnownSkills::class)

    assertEquals(1, known?.levelOf(EMBER))
    assertEquals(0, known?.levelOf(LATER), "learned at Lv 4, one above the species")
  }

  @Test
  fun `a mob knows a later skill at a higher level`() {
    every { bestiaRepository.findAll() } returns listOf(
      Bestia(id = 1L, identifier = "blob", levelMin = 30, levelMax = 30, experienceReward = 5, health = 10, mana = 8)
    )
    every { bestiaSkillRepository.findAllLearned() } returns listOf(LearnedSkill(1, EMBER, 21))

    val id = sut.spawnMob(testWorld().also { world = it }, bestiaId = 1L, pos = Vec3L(0, 0, 0))

    assertEquals(3, world.get(id, KnownSkills::class)?.levelOf(EMBER))
  }

  @Test
  fun `a wild mob fights with the skills its learnset marks active`() {
    every { bestiaRepository.findAll() } returns listOf(
      Bestia(id = 1L, identifier = "blob", levelMin = 3, levelMax = 3, experienceReward = 5, health = 10, mana = 8, aiProfile = "wild")
    )
    every { bestiaSkillRepository.findAllLearned() } returns listOf(
      LearnedSkill(1, EMBER, 1, active = true, range = 6),
      LearnedSkill(1, LATER, 2)
    )
    val profile = mockk<AiProfile>()
    val given = slot<List<SkillAttack>>()
    every { profile.withSkillAttacks(capture(given)) } returns profile
    val registry = mockk<AiProfileRegistry>()
    every { registry.get("wild") } returns profile

    BestiaEntitySpawner(
      bestiaCatalogue = catalogue,
      aiProfileRegistry = registry,
      aiAgentFactory = mockk<AiAgentFactory>(relaxed = true),
      movementProfileRegistry = MovementProfileRegistry().apply { load() },
      statusEffectService = mockk(relaxed = true),
      combatValuesPool = CombatValuesPool()
    ).spawnMob(testWorld(), bestiaId = 1L, pos = Vec3L(0, 0, 0))

    assertEquals(listOf(SkillAttack(id = "skill-$EMBER", range = 6, skillId = EMBER)), given.captured)
  }

  @Test
  fun `a burst around the caster only reaches as far as its radius, whatever range its row names`() {
    val aimed = LearnedSkill(1, EMBER, 1, range = 6, aoeRadius = 2.0)

    assertEquals(6, aimed.reach)
    assertEquals(2, aimed.copy(mechanics = SkillMechanics(selfCentred = true)).reach)
    assertEquals(1, LearnedSkill(1, EMBER, 1).reach)
  }

  @Test
  fun `a shout only reaches as far as it is heard, whatever range its row names`() {
    val growl = LearnedSkill(1, EMBER, 1, range = 6, mechanics = SkillMechanics(selfCentred = true, reach = 3))

    assertEquals(3, growl.reach)
  }

  @Test
  fun `a mob without a learnset gets no KnownSkills at all`() {
    every { bestiaSkillRepository.findAllLearned() } returns emptyList()
    val world = testWorld()

    val id = sut.spawnMob(world, bestiaId = 1L, pos = Vec3L(0, 0, 0))

    assertNull(world.get(id, KnownSkills::class))
  }

  private var world = testWorld()

  private companion object {
    const val EMBER = 1000L
    const val LATER = 1001L
  }
}
