package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.observe.DeedFact
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.fact.FactService
import net.bestia.zone.fact.FactSource
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.questgen.cult.CultSigns
import net.bestia.zone.questgen.cult.HiddenFaithful
import org.junit.jupiter.api.Test

class CultSignsTest {

  private val world = testWorld()
  private val master = world.createEntity { add(it, Account(ACCOUNT)) }
  private val faithful = mockk<HiddenFaithful> {
    every { of(any()) } returns emptyMap()
    every { of(HIDDEN) } returns mapOf(3 to 7)
  }
  private val facts = mockk<FactService>(relaxed = true)

  private val signs = CultSigns(faithful, facts)

  @Test
  fun `a prayer at a hidden cult's sanctuary teaches its sign`() {
    signs.onDeed(world, DeedFact(master, DeedFact.Deed.EXAMINED, WorldTarget.sanctuary(HIDDEN)))

    verify { facts.learnAsPlayed(ACCOUNT, CultSigns.signOf(HIDDEN), FactSource.CARRIER) }
  }

  @Test
  fun `a cult with nobody left in hiding has no sign to learn`() {
    signs.onDeed(world, DeedFact(master, DeedFact.Deed.EXAMINED, WorldTarget.sanctuary(GONE)))

    verify(exactly = 0) { facts.learnAsPlayed(any(), any(), any()) }
  }

  private companion object {
    const val ACCOUNT = 8L
    const val HIDDEN = 4
    const val GONE = 5
  }
}
