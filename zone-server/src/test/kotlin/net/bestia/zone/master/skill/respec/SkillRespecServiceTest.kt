package net.bestia.zone.master.skill.respec

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.master.skill.MasterSkillTreeService
import net.bestia.zone.master.skill.respec.SkillRespecService.Outcome
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SkillRespecServiceTest {

  private val world: EcsWorld = testWorld()
  private val skillTree = mockk<MasterSkillTreeService>()
  private val coins = mockk<CoinPayments>()
  private val config = RespecConfig(prices = listOf(100, 500))

  private val service = SkillRespecService(skillTree, coins, config, mockk(relaxed = true), mockk(relaxed = true))

  private fun givenMaster(respecs: Int = 0, invested: Int = 6): EntityId {
    val id = world.createEntity { id ->
      add(id, Master(MASTER_ID, "forgetful"))
      add(id, KnownSkills(mutableMapOf()))
      add(id, SkillRespecs(respecs))
    }
    every { skillTree.investedLevels(any()) } returns if (invested > 0) mapOf(SKILL_ID to invested) else emptyMap()
    every { skillTree.forgetAll(any(), any(), id) } returns invested

    return id
  }

  private fun respecsOf(id: EntityId) = world.get(id, SkillRespecs::class)!!.count

  @Test
  fun `the price rises with each respec and the last one repeats`() {
    assertEquals(listOf(100L, 500L, 500L), (0..2).map { config.priceAfter(it) })
  }

  @Test
  fun `a paid respec forgets the skills and counts`() {
    val id = givenMaster()
    every { coins.pay(any(), id, MASTER_ID, 100, CoinSource.RESPEC) } returns true

    assertEquals(Outcome.Done(6), service.respec(world, ACCOUNT_ID, id, quotedRespecs = 0))
    assertEquals(1, respecsOf(id))
    verify { skillTree.forgetAll(world, ACCOUNT_ID, id) }
  }

  @Test
  fun `a master who cannot pay keeps everything`() {
    val id = givenMaster()
    every { coins.pay(any(), any(), any(), any(), any()) } returns false

    assertEquals(Outcome.CannotAfford(100), service.respec(world, ACCOUNT_ID, id, quotedRespecs = 0))
    assertEquals(0, respecsOf(id))
    verify(exactly = 0) { skillTree.forgetAll(any(), any(), any()) }
  }

  @Test
  fun `a stale quote shows the new price and takes nothing`() {
    val id = givenMaster(respecs = 1)

    val outcome = service.respec(world, ACCOUNT_ID, id, quotedRespecs = 0)

    assertEquals(Outcome.PriceChanged(SkillRespecService.Quote(points = 6, price = 500, respecs = 1)), outcome)
    verify(exactly = 0) { coins.pay(any(), any(), any(), any(), any()) }
  }

  @Test
  fun `nothing learned is nothing to pay for`() {
    val id = givenMaster(invested = 0)

    assertEquals(Outcome.NothingToForget, service.respec(world, ACCOUNT_ID, id, quotedRespecs = 0))
    verify(exactly = 0) { coins.pay(any(), any(), any(), any(), any()) }
  }

  private companion object {
    const val ACCOUNT_ID = 1L
    const val MASTER_ID = 7L
    const val SKILL_ID = 3L
  }
}
