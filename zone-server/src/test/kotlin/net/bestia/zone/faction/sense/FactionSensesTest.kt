package net.bestia.zone.faction.sense

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Faction
import net.bestia.worldgen.place.Province
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.casting.sense.SenseKind
import net.bestia.zone.casting.sense.SenseMark
import net.bestia.zone.casting.sense.SenseMarksSMSG
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.mana.ManaConcentrationService
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.persistence.StoredSealStone
import net.bestia.zone.worldevent.rift.Rifts
import net.bestia.zone.worldevent.rift.SealStones
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class FactionSensesTest {

  private val world = testWorld()
  private val mana = mockk<ManaConcentrationService>()

  /** West of x = 0 is province 1, east of it province 2. */
  private val provinces = mockk<ProvinceService> {
    every { provinceAt(any(), any()) } answers { provinceIndexed(if (firstArg<Double>() < 0) 1 else 2) }
  }
  private val sealStones = mockk<SealStones>()
  private val rifts = mockk<Rifts>()
  private val rallies = FactionRallies()
  private val worldService = mockk<WorldService> { every { config.voxelSize } returns 2.0 }
  private val messages = mockk<OutMessageProcessor>(relaxed = true)
  private val sut = FactionSenses(mana, provinces, sealStones, rifts, rallies, worldService, messages)

  @Test
  fun `Measure tells the exact mana and its tier where the caster stands`() {
    val caster = caster(at = Vec3L(10, 20, 0))
    every { mana.densityAt(Vec3L(10, 20, 0)) } returns 0.473
    every { rifts.active() } returns emptyList()

    sut.measure(world, caster)

    val mark = SenseMark(SenseKind.MANA_MEASURE, 20.0, 40.0, label = "UNEASY", refId = 47)
    verify { messages.sendToPlayer(ACCOUNT_ID, SenseMarksSMSG(listOf(mark), 30)) }
  }

  @Test
  fun `Measure also marks a rift seed within 300 m, and no open rift or farther seed`() {
    val caster = caster(at = Vec3L(10, 20, 0))
    every { mana.densityAt(any()) } returns 0.473
    every { rifts.active() } returns listOf(
      StoredRift(x = 300.0, y = 40.0, provinceIndex = 2, formedAtSecond = 0, opensAtSecond = 0),
      StoredRift(x = 330.0, y = 40.0, provinceIndex = 2, formedAtSecond = 0, opensAtSecond = 0),
      StoredRift(x = 100.0, y = 40.0, provinceIndex = 2, formedAtSecond = 0, opensAtSecond = 0)
        .also { it.phase = StoredRift.Phase.OPEN },
    )

    sut.measure(world, caster)

    val marks = listOf(
      SenseMark(SenseKind.MANA_MEASURE, 20.0, 40.0, label = "UNEASY", refId = 47),
      SenseMark(SenseKind.RIFT_KNOT, 300.0, 40.0),
    )
    verify { messages.sendToPlayer(ACCOUNT_ID, SenseMarksSMSG(marks, 30)) }
  }

  @Test
  fun `Scent the Wound shows the seal stones and rift knots of the caster's province only`() {
    val caster = caster(at = Vec3L(10, 20, 0))
    every { sealStones.all() } returns listOf(StoredSealStone(x = 50, y = 5), StoredSealStone(x = -50, y = 5))
    every { rifts.active() } returns listOf(
      StoredRift(x = 300.0, y = 7.0, provinceIndex = 2, formedAtSecond = 0, opensAtSecond = 0),
      StoredRift(x = 400.0, y = 7.0, provinceIndex = 2, formedAtSecond = 0, opensAtSecond = 0).also { it.phase = StoredRift.Phase.OPEN },
      StoredRift(x = -300.0, y = 7.0, provinceIndex = 1, formedAtSecond = 0, opensAtSecond = 0),
    )

    sut.scentWounds(world, caster)

    val marks = listOf(SenseMark(SenseKind.SEAL_STONE, 100.0, 10.0), SenseMark(SenseKind.RIFT_KNOT, 300.0, 7.0))
    verify { messages.sendToPlayer(ACCOUNT_ID, SenseMarksSMSG(marks, 120)) }
  }

  @Test
  fun `Rally calls the caster's Order to its spot`() {
    val caster = caster(at = Vec3L(10, 20, 0))

    sut.rally(world, caster)

    val rally = rallies.activeFor(Faction.CHAOS)!!
    assertEquals(Triple(20.0, 40.0, "Ash"), Triple(rally.eastMetres, rally.northMetres, rally.caller))
  }

  private fun caster(at: Vec3L): EntityId {
    return world.createEntity { id ->
      add(id, Account(accountId = ACCOUNT_ID))
      add(id, Master(masterId = 42, name = "Ash"))
      add(id, Position.fromVec3(at))
      add(id, FactionMembership(Faction.CHAOS))
    }
  }

  private fun provinceIndexed(index: Int): Province {
    return Province(index, "P$index", Province.Seat(Province.SeatKind.WILD, Vec2d(0.0, 0.0), index), listOf(index))
  }

  private companion object {
    const val ACCOUNT_ID = 7L
  }
}
