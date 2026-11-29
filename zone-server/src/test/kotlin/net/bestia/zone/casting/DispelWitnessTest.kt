package net.bestia.zone.casting

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.ecs.core.testWorld
import org.junit.jupiter.api.Test

class DispelWitnessTest {

  private val world = testWorld()
  private val statusEffects = mockk<StatusEffectService>()
  private val witness = mockk<DispelWitness>(relaxed = true)
  private val services = mockk<SkillWorldServices>(relaxed = true) {
    every { statusEffects } returns this@DispelWitnessTest.statusEffects
    every { dispelWitness } returns witness
  }
  private val sut = BudgetedSkillWorld(world, SkillBudget(64, 32, 250L), services, CASTER, skillId = 58, skillLevel = 5)

  @Test
  fun `a Dispel that lifted something is witnessed with its caster`() {
    every { statusEffects.dispel(world, TARGET, any(), any(), any()) } returns 1

    sut.dispelAll(TARGET, baseChancePercent = 100)

    verify { witness.lifted(world, TARGET, CASTER) }
  }

  @Test
  fun `a Dispel that lifted nothing is not`() {
    every { statusEffects.dispel(world, TARGET, any(), any(), any()) } returns 0

    sut.dispelAll(TARGET, baseChancePercent = 100)

    verify(exactly = 0) { witness.lifted(any(), any(), any()) }
  }

  private companion object {
    const val CASTER = 1L
    const val TARGET = 2L
  }
}
