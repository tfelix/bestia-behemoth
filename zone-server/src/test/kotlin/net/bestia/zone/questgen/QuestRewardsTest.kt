package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.ecs.exp.GainExp
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.heirloom.Heirlooms
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.questgen.ending.QuestGear
import net.bestia.zone.questgen.ending.QuestRewards
import net.bestia.zone.questgen.ending.QuestRewards.Ending
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.workexp.ExpPayout
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class QuestRewardsTest {

  private val world = testWorld()
  private val master = world.createEntity { id -> add(id, Master(masterId = MASTER, name = "Ayla")) }

  // Runs what is posted at once, as the next tick would.
  private val view = mockk<WorldView> {
    every { post(any()) } answers { firstArg<World.() -> Unit>().invoke(world) }
  }
  private val sessions = mockk<ConnectionInfoService> { every { activeMasters() } returns mapOf(ACCOUNT to MASTER) }
  private val masters = mockk<MasterEntityResolver> { every { selectedMasterEntityOf(ACCOUNT) } returns master }
  private val honor = mockk<HonorService>(relaxed = true)
  private val economy = mockk<SettlementEconomyService> { every { payReward(HOME, any(), any()) } returns 340 }
  private val coins = mockk<CommodityItems> { every { coinItemId() } returns COIN }
  private val config = QuestgenConfig()
  private val gift = CreateItemIntent(SWORD, 1)
  private val gear = mockk<QuestGear> { every { at(any(), any()) } returns gift }
  private val heirlooms = mockk<Heirlooms> { every { at(any()) } returns null }

  private val rewards = QuestRewards(view, sessions, honor, economy, coins, config, ExpPayout(masters), gear, heirlooms, masters)
  private val plan = lostRelicPlan(artifact = 3, WorldTarget.townsfolk(1), home = HOME)

  @Test
  fun `bringing the artifact home pays experience, the town's honor and coins from its treasury`() {
    rewards.pay(MASTER, plan, Ending.RETURN)

    assertEquals(rewards.expFor(plan), world.get(master, GainExp::class)!!.value)
    verify { honor.changeSettlement(MASTER, "Ayla", HOME, config.returnHonor) }
    val paid = world.get(master, CreateItemsIntent::class)!!.grants.single()
    assertEquals(COIN to 340, paid.itemId to paid.amount)
  }

  @Test
  fun `keeping it pays experience only, and its home town thinks less of the master`() {
    rewards.pay(MASTER, plan, Ending.KEEP)

    assertEquals(rewards.expFor(plan), world.get(master, GainExp::class)!!.value)
    verify { honor.changeSettlement(MASTER, "Ayla", HOME, -config.keepHonorLoss) }
    assertNull(world.get(master, CreateItemsIntent::class))
  }

  @Test
  fun `the town that was told the news thinks more of the master`() {
    rewards.pay(MASTER, carryNewsPlan(from = 4, to = HOME, rumourId = 12), Ending.KEEP)

    verify { honor.changeSettlement(MASTER, "Ayla", HOME, config.newsHonor) }
    assertNull(world.get(master, CreateItemsIntent::class), "news is paid in thanks")
  }

  @Test
  fun `a family gives a piece of gear for the quest's level, finer from an old house`() {
    val heirloom = heirloomPlan(town = HOME, site = 3, order = 1).copy(suggestedLevel = 24)
    rewards.pay(MASTER, heirloom, Ending.KEEP)

    verify { gear.at(24, finer = false) }
    verify { honor.changeSettlement(MASTER, "Ayla", HOME, config.heirloomHonor) }
    assertEquals(gift, world.get(master, CreateItemsIntent::class)!!.grants.single())

    every { heirlooms.at(WorldTarget.remains(3, 1)) } returns mockk { every { house } returns 2 }
    rewards.pay(MASTER, heirloom, Ending.KEEP)
    verify { gear.at(24, finer = true) }
  }

  @Test
  fun `a temple pays each helper by their share, and a point of honor per five units given in all`() {
    val temple = templeNeedPlan(town = HOME, good = 7, amount = 60, level = 30)

    rewards.payTempleShare(world, master, MASTER, temple, QuestRewards.TempleShare(given = 15, givenBefore = 3, required = 60))

    assertEquals(rewards.expFor(temple) / 4, world.get(master, GainExp::class)!!.value)
    verify { honor.changeSettlement(MASTER, "Ayla", HOME, 3) }
  }

  @Test
  fun `a single unit still earns some experience but no honor yet`() {
    rewards.payTempleShare(world, master, MASTER, templeNeedPlan(town = HOME, good = 7, amount = 60), QuestRewards.TempleShare(1, 0, 60))

    assertEquals(1, world.get(master, GainExp::class)!!.value)
    verify(exactly = 0) { honor.changeSettlement(any(), any(), any(), any()) }
  }

  @Test
  fun `a quest ends as a return only when its last step was the bring step`() {
    assertEquals(Ending.RETURN, Ending.of(plan, lastStage = 3))
    assertEquals(Ending.KEEP, Ending.of(plan, lastStage = 2))
    assertEquals(Ending.KEEP, Ending.of(lostRelicPlan(artifact = 3, WorldTarget.townsfolk(1)), lastStage = 1))
  }

  private companion object {
    const val ACCOUNT = 8L
    const val MASTER = 80L
    const val HOME = 6
    const val COIN = 1L
    const val SWORD = 40L
  }
}
