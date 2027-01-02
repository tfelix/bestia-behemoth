package net.bestia.zone.crafting.station

import net.bestia.protocol.CastingComponentSmsgProto.CastWork
import net.bestia.zone.bestia.diary.BestiaHappened
import net.bestia.zone.bestia.diary.BestiaNews
import net.bestia.zone.prop.station.QueueEntry
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.crafting.CraftingService
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.CampfireService
import net.bestia.zone.crafting.station.StationFixture.Companion.ACCOUNT
import net.bestia.zone.crafting.station.StationFixture.Companion.OWNER
import net.bestia.zone.crafting.station.StationFixture.Companion.PLANK
import net.bestia.zone.crafting.station.StationFixture.Companion.RECIPE
import net.bestia.zone.crafting.station.StationFixture.Companion.STATION
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.SMSG
import net.bestia.zone.prop.station.WorkAssignment
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class StationWorkSystemTest {

  private val now = Instant.parse("2026-11-10T12:00:00Z")
  private val clock = Clock.fixed(now, ZoneOffset.UTC)
  private val crafting = mockk<CraftingService>().also {
    every { it.craftSecondsFor(any(), any()) } returns 4f
    every { it.refusalToQueue(any(), any()) } returns null
    every { it.produceFromStation(any(), any(), any(), any()) } just runs
  }
  private val profiles = mockk<CrafterProfiles>(relaxed = true)
  private val campfires = mockk<CampfireService>(relaxed = true)
  private val work = StationWork()
  private val told = mutableListOf<BestiaHappened>()
  private val sent = mutableListOf<StationStateSMSG>()
  private val out = mockk<OutMessageProcessor>().also {
    every { it.sendToPlayer(ACCOUNT, any<SMSG>()) } answers { sent += secondArg<StationStateSMSG>() }
  }

  @Test
  fun `the owner next to the station makes one item at a time from what it holds`() {
    val fixture = queued(amount = 2)
    val owner = online(fixture, fixture.givenOwner(planks = 0))

    system(fixture).update(fixture.world, 4f)

    verify(exactly = 1) { crafting.produceFromStation(fixture.world, owner, any(), fixture.recipe) }
    assertEquals(listOf(QueueEntry(RECIPE, 2, done = 1)), fixture.station.queue)
    assertEquals(mapOf(PLANK to 2), fixture.station.held)
  }

  @Test
  fun `the last item of an entry takes it off the queue`() {
    val fixture = queued(amount = 1)
    online(fixture, fixture.givenOwner(planks = 0))

    system(fixture).update(fixture.world, 4f)

    assertTrue(fixture.station.queue.isEmpty())
    assertTrue(fixture.station.held.isEmpty())
  }

  @Test
  fun `a worker walking away pauses the queue and keeps the ingredients`() {
    val fixture = queued(amount = 2)
    val owner = online(fixture, fixture.givenOwner(planks = 0))
    system(fixture).update(fixture.world, 1f)

    fixture.world.add(owner, Position.fromVec3(Vec3L(20, 0, 0)))
    system(fixture).update(fixture.world, 4f)

    assertEquals(StationPause.WORKER_AWAY, work.of(STATION).pause)
    assertEquals(1f, work.of(STATION).seconds)
    assertEquals(mapOf(PLANK to 4), fixture.station.held)
  }

  @Test
  fun `a worker is seen at work while the queue gets on, and no longer once it pauses`() {
    val fixture = queued(amount = 2)
    val owner = online(fixture, fixture.givenOwner(planks = 0))

    system(fixture).update(fixture.world, 1f)
    system(fixture).update(fixture.world, 1f)

    val expected = StationWorking(CastWork.CAST_WORK_SAWING, fixture.station.position)
    assertEquals(expected, fixture.world.get(owner, StationWorking::class))

    fixture.world.add(owner, Position.fromVec3(Vec3L(20, 0, 0)))
    system(fixture).update(fixture.world, 1f)

    assertNull(fixture.world.get(owner, StationWorking::class))
  }

  @Test
  fun `a worker whose queue is done is no longer seen at work`() {
    val fixture = queued(amount = 1)
    val owner = online(fixture, fixture.givenOwner(planks = 0))
    system(fixture).update(fixture.world, 1f)

    system(fixture).update(fixture.world, 4f)
    system(fixture).update(fixture.world, 1f)

    assertNull(fixture.world.get(owner, StationWorking::class))
  }

  @Test
  fun `an owner who is not playing works nothing`() {
    val fixture = queued(amount = 2)
    fixture.givenOwner(planks = 0)

    system(fixture).update(fixture.world, 4f)

    verify(exactly = 0) { crafting.produceFromStation(any(), any(), any(), any()) }
    assertEquals(0f, work.of(STATION).seconds)
  }

  @Test
  fun `a bag with no room for the item pauses rather than dropping it`() {
    val fixture = queued(amount = 2)
    online(fixture, fixture.givenOwner(planks = 0, maxWeight = 5))

    system(fixture).update(fixture.world, 4f)

    assertEquals(StationPause.BAG_FULL, work.of(STATION).pause)
  }

  @Test
  fun `a campfire that went out pauses the queue`() {
    val fixture = queued(amount = 2, StationFixture(StaticEntityKind.CAMPFIRE, burnsOutAt = now.minusSeconds(1)))
    online(fixture, fixture.givenOwner(planks = 0))

    system(fixture).update(fixture.world, 4f)

    assertEquals(StationPause.STATION_OUT, work.of(STATION).pause)
  }

  @Test
  fun `a station waiting for a free crafter is not worked by its owner`() {
    val fixture = queued(amount = 2)
    fixture.station = fixture.station.copy(takesAnyCrafter = true)
    online(fixture, fixture.givenOwner(planks = 0))

    system(fixture).update(fixture.world, 4f)

    verify(exactly = 0) { crafting.produceFromStation(any(), any(), any(), any()) }
    assertEquals(mapOf(PLANK to 4), fixture.station.held)
  }

  /** Nobody asks for the station's state when a crafter claims it, so the system has to notice. */
  @Test
  fun `the owner hears that a free crafter started, and nothing more until something changes`() {
    val fixture = queued(amount = 2)
    fixture.station = fixture.station.copy(takesAnyCrafter = true)
    val bestia = fixture.givenBestia()
    every { profiles.crafterFor(fixture.world, bestia, OWNER) } returns
      fixture.crafters.Crafter(Master(OWNER, "Joiner"), StationFixture.PLAYER_BESTIA, null, null)
    states(fixture).send(fixture.world, fixture.station)

    fixture.workers.claim(fixture.world, bestia, STATION)
    val system = system(fixture)
    repeat(3) { system.update(fixture.world, 0.5f) }

    assertEquals(listOf(StationPause.NO_FREE_CRAFTER, StationPause.NONE), sent.map { it.pause })
  }

  @Test
  fun `a master moves on when a bestia takes over the station`() {
    val fixture = queued(amount = 2)
    val owner = online(fixture, fixture.givenOwner(planks = 0))
    system(fixture).update(fixture.world, 1f)
    assertEquals(STATION, fixture.world.get(owner, WorkAssignment::class)?.structureId)

    givenBestiaWorker(fixture)
    system(fixture).update(fixture.world, 1f)

    assertNull(fixture.world.get(owner, WorkAssignment::class))
    assertEquals(2f, work.of(STATION).seconds, "only one of them works in a tick")
  }

  @Test
  fun `a free crafter whose station has nothing left to do is let go, a picked bestia is not`() {
    val fixture = StationFixture()
    val bestia = fixture.givenBestia()
    fixture.workers.assign(fixture.world, bestia, fixture.station)

    system(fixture).update(fixture.world, 1f)
    assertEquals(STATION, fixture.world.get(bestia, WorkAssignment::class)?.structureId)

    fixture.station = fixture.station.copy(takesAnyCrafter = true)
    system(fixture).update(fixture.world, 1f)

    assertNull(fixture.world.get(bestia, WorkAssignment::class))
    assertTrue(fixture.station.waitsForCrafter)
  }

  @Test
  fun `a bestia working a campfire keeps it burning, its owner adds wood by hand`() {
    val fixture = queued(amount = 2, StationFixture(StaticEntityKind.CAMPFIRE, burnsOutAt = now.plusSeconds(60)))
    online(fixture, fixture.givenOwner(planks = 0))

    system(fixture).update(fixture.world, 1f)
    verify(exactly = 0) { campfires.addWoodFromChest(any(), any()) }

    fixture.workers.assign(fixture.world, fixture.givenBestia(), fixture.station)
    system(fixture).update(fixture.world, 1f)
    verify { campfires.addWoodFromChest(fixture.world, STATION) }
  }

  /** The whole point of a bestia worker: the queue goes on with nobody playing. */
  @Test
  fun `a bestia keeps working while its master is logged out`() {
    val fixture = queued(amount = 2)
    val bestia = fixture.givenBestia()
    fixture.workers.assign(fixture.world, bestia, fixture.station)
    every { profiles.crafterFor(fixture.world, bestia, OWNER) } returns
      fixture.crafters.Crafter(Master(OWNER, "Joiner"), StationFixture.PLAYER_BESTIA, null, null)

    system(fixture).update(fixture.world, 4f)

    verify { crafting.produceFromStation(fixture.world, bestia, any(), fixture.recipe) }
    assertEquals(listOf(QueueEntry(RECIPE, 2, done = 1)), fixture.station.queue)
  }

  @Test
  fun `a bestia that finishes the queue tells its master's diary`() {
    val fixture = queued(amount = 1)
    givenBestiaWorker(fixture)

    system(fixture).update(fixture.world, 4f)

    assertEquals(listOf(BestiaHappened.Kind.QUEUE_FINISHED), told.map { it.kind })
    assertEquals(StationFixture.PLAYER_BESTIA, told.single().playerBestiaId)
  }

  @Test
  fun `a fire going out under a bestia is told once, a full bag not at all`() {
    val fixture = queued(amount = 2, StationFixture(StaticEntityKind.CAMPFIRE, burnsOutAt = now.minusSeconds(1)))
    givenBestiaWorker(fixture)

    system(fixture).update(fixture.world, 4f)
    system(fixture).update(fixture.world, 4f)

    assertEquals(listOf("STATION_OUT"), told.map { it.reason })
  }

  /** Its master's skills can go down while it works. The queue then stands still, tick after tick. */
  @Test
  fun `an item beyond the worker's skill stops the queue before any work, and is told once`() {
    val fixture = queued(amount = 2)
    givenBestiaWorker(fixture)
    every { crafting.refusalToQueue(any(), any()) } returns OpError.CRAFT_NOT_POSSIBLE

    val system = system(fixture)
    repeat(3) { system.update(fixture.world, 4f) }

    verify(exactly = 0) { crafting.produceFromStation(any(), any(), any(), any()) }
    assertEquals(0f, work.of(STATION).seconds)
    assertEquals(listOf("CANNOT_CRAFT"), told.map { it.reason })
  }

  private fun givenBestiaWorker(fixture: StationFixture) {
    val bestia = fixture.givenBestia()
    fixture.workers.assign(fixture.world, bestia, fixture.station)
    every { profiles.crafterFor(fixture.world, bestia, OWNER) } returns
      fixture.crafters.Crafter(Master(OWNER, "Joiner"), StationFixture.PLAYER_BESTIA, null, null)
  }

  @Test
  fun `a bestia worker waits while what its absent master knows is loading`() {
    val fixture = queued(amount = 2)
    val bestia = fixture.givenBestia()
    fixture.workers.assign(fixture.world, bestia, fixture.station)
    every { profiles.crafterFor(any(), any(), any()) } returns null

    system(fixture).update(fixture.world, 4f)

    assertEquals(StationPause.WORKER_OFFLINE, work.of(STATION).pause)
  }

  private fun queued(amount: Int, fixture: StationFixture = StationFixture()): StationFixture {
    fixture.station = fixture.station.copy(queue = listOf(QueueEntry(RECIPE, amount)), held = mapOf(PLANK to amount * 2))
    return fixture
  }

  private fun online(fixture: StationFixture, master: EntityId): EntityId {
    fixture.connections.activateSession(ACCOUNT, masterId = OWNER, masterEntityId = master)
    return master
  }

  private fun system(fixture: StationFixture): StationWorkSystem {
    return StationWorkSystem(
      structures = fixture.structures,
      recipes = fixture.recipes,
      crafting = crafting,
      crafters = fixture.crafters,
      profiles = profiles,
      workers = fixture.workers,
      masterWorkplaces = MasterWorkplaces(fixture.structures, fixture.workers, work, states(fixture), clock),
      itemTemplates = fixture.itemTemplates,
      work = work,
      states = states(fixture),
      campfires = campfires,
      clock = clock,
      news = BestiaNews { told += it },
    )
  }

  private fun states(fixture: StationFixture): StationStateSender {
    return StationStateSender(work, StationPauses(work, fixture.workers), fixture.workers, out, shafts = mockk())
  }
}
