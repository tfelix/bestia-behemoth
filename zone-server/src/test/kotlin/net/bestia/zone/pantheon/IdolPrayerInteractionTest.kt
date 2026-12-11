package net.bestia.zone.pantheon

import net.bestia.zone.entity.observe.Deeds
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Domain
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.observe.DeedFact
import net.bestia.zone.entity.observe.DeedObserver
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.pantheon.PatronBlessings.Outcome
import net.bestia.zone.text.ReadableSMSG
import net.bestia.zone.world.settlement.TownCovering
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IdolPrayerInteractionTest {

  private val world = testWorld()
  private val master = world.createEntity { id -> add(id, Account(ACCOUNT)) }
  private val towns = mockk<TownCovering> {
    every { settlementAt(any()) } returns null
    every { settlementAt(IN_TOWN) } returns TOWN
  }
  private val patrons = mockk<TownPatrons> { every { of(TOWN) } returns TownPatron(TOWN, 0, Domain.SEA, null) }
  private val blessings = mockk<PatronBlessings> {
    every { bless(any(), master, TOWN) } returns Outcome.BLESSED
    every { blessAtIdol(any(), master, any(), any()) } returns Outcome.ALREADY_TODAY
  }
  private val masters = mockk<MasterEntityResolver> { every { masterEntityOf(any(), master) } returns master }
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val deeds = mutableListOf<DeedFact>()
  private val deedObserver = object : DeedObserver {
    override fun onDeed(world: World, deed: DeedFact) {
      deeds += deed
    }
  }

  private val furnishings = mockk<TempleFurnishings> {
    every { cultOfSanctuaryAt(any()) } returns null
    every { cultOfSanctuaryAt(AT_SANCTUARY) } returns CULT
  }

  private val prayer = IdolPrayerInteraction(towns, patrons, blessings, masters, out, furnishings, Deeds(listOf(deedObserver)))

  @Test
  fun `in a town's temple the town's god answers, as its priest would`() {
    prayer.interact(world, master, idolAt(IN_TOWN, Domain.HUNT))

    verify { blessings.bless(any(), master, TOWN) }
    verify { out.sendToPlayer(ACCOUNT, match<ReadableSMSG> { it.text.key == "READABLE_IDOL_BLESSED" }) }
    assertEquals(listOf(DeedFact(master, DeedFact.Deed.EXAMINED, WorldTarget.idol(TOWN))), deeds, "a quest may wait for the prayer")
  }

  @Test
  fun `an idol in the wild blesses in the name of the god it shows`() {
    prayer.interact(world, master, idolAt(IN_THE_WILD, Domain.HUNT))

    verify { blessings.blessAtIdol(any(), master, any(), Domain.HUNT) }
    verify { out.sendToPlayer(ACCOUNT, match<ReadableSMSG> { it.text.key == "READABLE_IDOL_ALREADY" }) }
    assertTrue(deeds.isEmpty())
  }

  @Test
  fun `a prayer at a cult's sanctuary is a step a quest may wait for`() {
    prayer.interact(world, master, idolAt(AT_SANCTUARY, Domain.HUNT))

    assertEquals(listOf(DeedFact(master, DeedFact.Deed.EXAMINED, WorldTarget.sanctuary(CULT))), deeds)
  }

  private fun idolAt(at: Vec3L, domain: Domain): Long {
    return world.createEntity { id ->
      add(id, PropPose(at, 0f))
      add(id, StaticVisual(StaticEntityKind.TEMPLE_IDOL, domain.ordinal, 30))
    }
  }

  private companion object {
    const val ACCOUNT = 8L
    const val TOWN = 3
    val IN_TOWN = Vec3L(10, 10, 0)
    val IN_THE_WILD = Vec3L(900, 900, 0)
    const val CULT = 4
    val AT_SANCTUARY = Vec3L(500, 500, 0)
  }
}
