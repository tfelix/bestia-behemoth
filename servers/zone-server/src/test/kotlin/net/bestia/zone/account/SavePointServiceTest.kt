package net.bestia.zone.account

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.pipeline.TestWorlds
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.account.persistence.PlayerBestia
import net.bestia.zone.account.persistence.PlayerBestiaRepository
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.ArrivalScatter
import net.bestia.zone.world.SpawnPointAvailability
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.persistence.MasterSpawnPoint
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.world.stream.ChunkStreamConfig
import net.bestia.zone.world.stream.DryLand
import org.junit.jupiter.api.Test
import java.awt.Color
import java.util.Optional
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SavePointServiceTest {

  private val masterId = 5L
  private val playerBestiaId = 7L

  private val world = TestWorlds.get(WorldConfig(seed = 9001L, widthCells = 48, heightCells = 48))
  private val worldService = mockk<WorldService> {
    every { generated } returns world
    every { config } returns world.config
    every { isLoaded } returns true
  }
  private val chunks = ChunkService(worldService, ChunkStreamConfig())

  /** Where the towns' ward stones stand. */
  private val nearTown = DryLand.find(world, chunks).let { Vec3L(it.voxelX, it.voxelY, it.surfaceZ.toLong()) }
  private val farTown = Vec3L(nearTown.x + 500, nearTown.y, nearTown.z)

  private val innDoor = Vec3L(nearTown.x + 1, nearTown.y, nearTown.z)

  private val master = Master(
    account = mockk(relaxed = true),
    slot = 0,
    name = "Tester",
    hairColor = Color.BLACK,
    skinColor = Color.WHITE,
    hair = Hairstyle.entries.first(),
    face = Face.entries.first(),
    body = BodyType.entries.first(),
  ).also { it.currentPosition = Vec3L(nearTown.x + 50, nearTown.y - 10, 12) }

  private val playerBestia = PlayerBestia(master = master, bestia = mockk(relaxed = true))

  private val masters = mockk<MasterRepository> {
    every { findById(masterId) } returns Optional.of(master)
  }
  private val playerBestias = mockk<PlayerBestiaRepository> {
    every { findById(playerBestiaId) } returns Optional.of(playerBestia)
  }

  private val startTowns = SpawnPointAvailability(chunks, fates = mockk()).apply {
    load(listOf(startTown("Far Town", farTown, rank = 0), startTown("Near Town", nearTown, rank = 1)))
  }

  private val sut = SavePointService(masters, playerBestias, startTowns, worldService)

  private fun startTown(name: String, position: Vec3L, rank: Int): MasterSpawnPoint {
    return MasterSpawnPoint(settlementIndex = rank, name, "town", population = 100, position, rank)
  }

  private fun assertBeside(stone: Vec3L, spot: Vec3L) {
    assertNotEquals(stone.x to stone.y, spot.x to spot.y, "stands inside the ward stone")
    assertTrue(abs(spot.x - stone.x) <= ArrivalScatter.RADIUS_TILES, "$spot is too far from the stone at $stone")
    assertTrue(abs(spot.y - stone.y) <= ArrivalScatter.RADIUS_TILES, "$spot is too far from the stone at $stone")
  }

  @Test
  fun `a master gets up exactly at the inn it made its save point`() {
    master.spawnPosition = innDoor
    master.homeSettlementName = "Far Town"

    assertEquals(innDoor, sut.forMaster(masterId))
    assertEquals("Far Town", master.homeSettlementName)
  }

  @Test
  fun `a master whose save point is a ward stone gets up beside it, and the save point stays on the stone`() {
    master.spawnPosition = nearTown

    val spots = (1..PICKS).map { sut.forMaster(masterId) }

    spots.forEach { assertBeside(nearTown, it) }
    assertTrue(spots.toSet().size > 1, "every one of $PICKS masters got up on the same tile")
    assertEquals(nearTown, master.spawnPosition)
  }

  @Test
  fun `a master without a save point gets the start town nearest to where it stands`() {
    assertBeside(nearTown, sut.forMaster(masterId))

    assertEquals(nearTown, master.spawnPosition)
    assertEquals("Near Town", master.homeSettlementName)
  }

  @Test
  fun `a master stays without a save point when the world offers no start town`() {
    startTowns.load(emptyList())

    assertEquals(Vec3L.ZERO, sut.forMaster(masterId))
    assertEquals("", master.homeSettlementName)
  }

  @Test
  fun `a bestia keeps its own save point`() {
    playerBestia.spawnPosition = Vec3L(1, 2, 3)

    assertEquals(Vec3L(1, 2, 3), sut.forPlayerBestia(playerBestiaId))
    assertEquals(Vec3L.ZERO, master.spawnPosition)
  }

  @Test
  fun `a bestia whose save point is a ward stone gets up beside it`() {
    playerBestia.spawnPosition = nearTown

    repeat(PICKS) { assertBeside(nearTown, sut.forPlayerBestia(playerBestiaId)) }
  }

  @Test
  fun `a bestia without a save point uses its master's`() {
    master.spawnPosition = innDoor

    assertEquals(innDoor, sut.forPlayerBestia(playerBestiaId))
  }

  @Test
  fun `a bestia whose master has no save point either gives its master the nearest start town`() {
    assertBeside(nearTown, sut.forPlayerBestia(playerBestiaId))

    assertEquals(nearTown, master.spawnPosition)
    assertEquals("Near Town", master.homeSettlementName)
  }

  private companion object {
    const val PICKS = 200
  }
}
