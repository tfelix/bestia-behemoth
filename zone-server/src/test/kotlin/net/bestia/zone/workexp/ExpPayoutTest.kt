package net.bestia.zone.workexp

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.battle.ecs.exp.GainExp
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExpPayoutTest {

  private val world = testWorld()
  private val sessions = mockk<ConnectionInfoService>(relaxed = true)
  private val taxed = mutableListOf<EntityId>()

  /** A guild of one rank at 10 %. */
  private val tenth = object : ExpLevy {
    override val reads: ComponentClassSet = emptySet()
    override fun levy(world: World, masterEntityId: EntityId, amount: Int): Int {
      taxed += masterEntityId
      return amount - amount / 10
    }
  }

  private val sut = ExpPayout(MasterEntityResolver(sessions), listOf(tenth))

  private fun master(): EntityId = world.createEntity { id ->
    add(id, Master(masterId = MASTER_ID, name = "Ayla"))
    add(id, Account(accountId = ACCOUNT_ID))
  }

  @Test
  fun `a master pays the guild tax before keeping the rest`() {
    val master = master()

    assertEquals(90, sut.pay(world, master, 100))

    assertEquals(90, world.get(master, GainExp::class)?.value)
    assertEquals(listOf(master), taxed)
  }

  @Test
  fun `a bestia keeps what is left after its master's tax`() {
    val master = master()
    val bestia = world.createEntity { id ->
      add(id, OwnedBestia(masterId = MASTER_ID, playerBestiaId = 3L))
      add(id, Account(accountId = ACCOUNT_ID))
    }
    every { sessions.isPlaying(ACCOUNT_ID, MASTER_ID) } returns true
    every { sessions.getSelectedMasterEntityId(ACCOUNT_ID) } returns master

    sut.pay(world, bestia, 100)

    assertEquals(90, world.get(bestia, GainExp::class)?.value)
    assertNull(world.get(master, GainExp::class))
    assertEquals(listOf(master), taxed)
  }

  @Test
  fun `nothing is paid for nothing`() {
    val master = master()

    assertEquals(0, sut.pay(world, master, 0))

    assertNull(world.get(master, GainExp::class))
    assertEquals(emptyList(), taxed)
  }

  private companion object {
    const val MASTER_ID = 42L
    const val ACCOUNT_ID = 7L
  }
}
