package net.bestia.zone.faction.temple

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Faction
import net.bestia.zone.casting.TempleRite
import net.bestia.zone.casting.sense.SenseKind
import net.bestia.zone.casting.sense.SenseMark
import net.bestia.zone.casting.sense.SenseMarksSMSG
import net.bestia.zone.doomsday.DoomsdayDirector
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.covenant.CovenantProgress
import net.bestia.zone.faction.covenant.FactionStandingSMSG
import net.bestia.zone.faction.deed.DeedSite
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.deed.FactionDeeds
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.mana.ManaConcentrationService
import net.bestia.zone.world.mana.ManaTier
import net.bestia.zone.world.stream.ChunkStreamInbox
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.rift.Rifts
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TempleServicesTest {

  private val world = testWorld()
  private val temples = TempleRegistry(mockk(relaxed = true), mockk<AsyncJobExecutor>(relaxed = true))
  private val temple = Temple(40L, Faction.ETERNITY, 4, Vec3L(100, 0, 0), 5L, Instant.EPOCH, Instant.EPOCH, standing = true)
  private var density = 0.5
  private val sites = mockk<TempleSites> { every { ownTempleAt(any(), any(), any()) } returns temple }
  private val mana = mockk<ManaConcentrationService>(relaxed = true) { every { densityAt(any()) } answers { density } }
  private val deeds = mockk<FactionDeeds>(relaxed = true)
  private val chunkStream = mockk<ChunkStreamInbox>(relaxed = true)
  private val config = FactionConfig(temples = FactionConfig.Temples(riteMotes = 3_000.0, riteRadiusMetres = 1_500.0, manaBandLow = 0.45, manaBandHigh = 0.55))
  private val rifts = mockk<Rifts> {
    every { active() } returns listOf(
      StoredRift(x = 300.0, y = 7.0, provinceIndex = 4, formedAtSecond = 0, opensAtSecond = 0).also { it.phase = StoredRift.Phase.OPEN; it.kindles = 2 },
      StoredRift(x = 400.0, y = 7.0, provinceIndex = 4, formedAtSecond = 0, opensAtSecond = 0),
      StoredRift(x = 500.0, y = 7.0, provinceIndex = 9, formedAtSecond = 0, opensAtSecond = 0).also { it.phase = StoredRift.Phase.OPEN },
    )
  }
  private val week = CovenantProgress.Week(3, false, emptyList(), null, emptySet())
  private val progress = mockk<CovenantProgress> { every { current() } returns week }
  private val doomsday = mockk<DoomsdayDirector> { every { status().tPercent } returns 87.4 }
  private val worldService = mockk<WorldService> { every { config.voxelSize } returns 1.0 }
  private val jobs = mockk<AsyncJobExecutor> { every { submit(any<Any>(), any()) } answers { secondArg<() -> Unit>().invoke() } }
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val sut = TempleServices(temples, sites, mana, deeds, chunkStream, rifts, progress, doomsday, worldService, jobs, out, config)

  init {
    temples.put(temple)
  }

  @Test
  fun `Flux raises the mana around the temple, Quiet lowers it, and each rite is a deed`() {
    val caster = member(Faction.ETERNITY, Vec3L(100, 3, 0))

    assertTrue(sut.holdRite(world, caster, TempleRite.FLUX))
    assertTrue(sut.holdRite(world, caster, TempleRite.QUIET))

    verify { mana.release(Vec3L(100, 0, 0), 3_000.0, 1_500.0) }
    verify { mana.release(Vec3L(100, 0, 0), -3_000.0, 1_500.0) }
    verify(exactly = 2) { deeds.record(world, caster, FactionDeed.TEMPLE_RITE, 4, DeedSite("temple:40", Vec3L(100, 0, 0))) }
  }

  @Test
  fun `Counterweight moves the mana toward the band and leaves it alone inside`() {
    val caster = member(Faction.ETERNITY, Vec3L(100, 3, 0))

    density = 0.3
    sut.holdRite(world, caster, TempleRite.COUNTERWEIGHT)
    density = 0.7
    sut.holdRite(world, caster, TempleRite.COUNTERWEIGHT)

    verify { mana.release(any(), 3_000.0, any()) }
    verify { mana.release(any(), -3_000.0, any()) }
  }

  @Test
  fun `no rite away from the Order's temple`() {
    every { sites.ownTempleAt(any(), any(), any()) } returns null

    assertFalse(sut.holdRite(world, member(Faction.ETERNITY, Vec3L(900, 0, 0)), TempleRite.FLUX))
  }

  @Test
  fun `Temple Road leads to the Order's nearest temple, and nowhere for an Order without one`() {
    assertTrue(sut.walkTempleRoad(world, member(Faction.ETERNITY, Vec3L(0, 0, 0))))
    verify { chunkStream.offerTeleport(ChunkStreamInbox.Teleport(7L, 106, 0)) }

    assertFalse(sut.walkTempleRoad(world, member(Faction.CHAOS, Vec3L(0, 0, 0))))
  }

  @Test
  fun `Vigil shows the open rifts and rift seeds of the temple's province, and how often each rift was kindled`() {
    sut.keepVigil(world, member(Faction.ETERNITY, Vec3L(100, 3, 0)))

    val marks = listOf(SenseMark(SenseKind.OPEN_RIFT, 300.0, 7.0, refId = 2), SenseMark(SenseKind.RIFT_KNOT, 400.0, 7.0))
    verify { out.sendToPlayer(7L, SenseMarksSMSG(marks, 120)) }
  }

  @Test
  fun `Read the Flux marks the temple with the mana there`() {
    density = 0.62

    sut.readTheFlux(world, member(Faction.ETERNITY, Vec3L(100, 3, 0)))

    val mark = SenseMark(SenseKind.MANA_MEASURE, 100.0, 0.0, label = ManaTier.of(0.62).name, refId = 62)
    verify { out.sendToPlayer(7L, SenseMarksSMSG(listOf(mark), 120)) }
  }

  @Test
  fun `the World Gauge tells where the world stands and the Covenant bars`() {
    sut.readWorldGauge(world, member(Faction.ETERNITY, Vec3L(100, 3, 0)))

    verify { out.sendToPlayer(7L, match<FactionStandingSMSG> { it.tPercent == 87 && it.week == week && it.faction == Faction.ETERNITY }) }
  }

  private fun member(faction: Faction, at: Vec3L): EntityId {
    return world.createEntity { id ->
      add(id, Account(7L))
      add(id, Master(masterId = 9L, name = "Ash"))
      add(id, FactionMembership(faction))
      add(id, Position.fromVec3(at))
    }
  }
}
