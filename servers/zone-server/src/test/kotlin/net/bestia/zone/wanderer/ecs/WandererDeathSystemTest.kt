package net.bestia.zone.wanderer.ecs

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.wanderer.CompanyLosses
import net.bestia.zone.navigation.route.GroundRoute
import org.junit.jupiter.api.Test

class WandererDeathSystemTest {

  private val losses = mockk<CompanyLosses>(relaxed = true)
  private val honor = mockk<HonorService>(relaxed = true)
  private val masters = mockk<MasterEntityResolver>()
  private val world = testWorld(systems = listOf(WandererDeathSystem(losses, honor, masters)))

  private val killer = world.createEntity { id ->
    add(id, Account(ACCOUNT))
    add(id, Position(1, 2, 0))
  }

  init {
    every { masters.masterEntityOrGhostOf(any(), ACCOUNT) } returns killer
  }

  @Test
  fun `a character killed by a player breaks up the company and costs honor`() {
    die(TakenDamage().also { it.addDamage(killer, 10) })

    verify(exactly = 1) { losses.killed("band", "singer", GroundRoute.Point(4, 5)) }
    verify { honor.record(any(), HonorAct.KILL_NPC, killer, Vec3L(1, 2, 0)) }
  }

  @Test
  fun `a character the weather killed is not lost`() {
    die(null)

    verify(exactly = 0) { losses.killed(any(), any(), any()) }
    verify(exactly = 0) { honor.record(any(), any(), any(), any()) }
  }

  private fun die(damage: TakenDamage?) {
    world.createEntity { id ->
      add(id, Wanderer("band", "singer"))
      add(id, Position(4, 5, 0))
      add(id, Dead())
      if (damage != null) add(id, damage)
    }
    world.tick(0.05f)
  }

  private companion object {
    const val ACCOUNT = 9L
  }
}
