package net.bestia.zone.prop.piece

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.ChunkFanOut
import net.bestia.zone.message.SMSG
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.PlayerStructureSource
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.structure.StructurePieceCatalogue
import net.bestia.zone.prop.piece.net.ChunkStructuresSMSG
import net.bestia.zone.prop.piece.net.StructureDeltaSMSG
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkSubscriptionService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.math.PI

class PieceStreamTest {

  private val column = ArrayList<StructureEntry>()

  private val structures: PlayerStructureRegistry = mockk {
    every { `in`(0, 0) } answers { column }
    every { `in`(neq(0), any()) } returns emptyList()
  }

  private val chunkSent = slot<(Long, ChunkPos) -> Unit>()

  private val subscriptions: ChunkSubscriptionService = mockk(relaxed = true) {
    every { onChunkSent(capture(chunkSent)) } returns Unit
    every { subscribersOfColumn(0, 0) } returns setOf(HOLDER)
  }

  private val sent = ArrayList<Pair<Collection<Long>, SMSG>>()

  private val fanOut = object : ChunkFanOut {
    override fun fanOut(accountIds: Collection<Long>, message: SMSG): Int {
      sent.add(accountIds to message)
      return accountIds.size
    }
  }

  private val worldService: WorldService = mockk {
    every { config } returns WorldConfig(seed = 1L, chunkSize = 32, voxelSize = 1.0)
  }

  private val catalogue = StructurePieceCatalogue().apply { load() }
  private val kinds = PropKindRegistry().also { it.load() }

  private val stream = PieceStream(structures, catalogue, kinds, subscriptions, fanOut, worldService)

  @Test
  fun `a column's standing pieces follow its terrain, and nothing else in it does`() {
    column += entry(1L, StaticEntityKind.STRUCTURE_WALL, yaw = (PI / 2).toFloat())
    column += entry(2L, StaticEntityKind.STRUCTURE_FLOOR, buildSeconds = 5f)
    column += entry(3L, StaticEntityKind.WORKBENCH)

    chunkSent.captured(ACCOUNT, ChunkPos(0, 0, 0))
    stream.flush()

    val message = sent.single().second as ChunkStructuresSMSG
    assertEquals(listOf(1L), message.pieces.map { it.pieceId })
    assertEquals(1, message.pieces.single().turns)
    assertEquals(setOf(ACCOUNT), sent.single().first.toSet())
  }

  @Test
  fun `hits on one piece in a tick reach its holders as one delta`() {
    val wall = entry(1L, StaticEntityKind.STRUCTURE_WALL).copy(missingHp = 150)

    stream.damaged(wall, 20)
    stream.damaged(wall, 30)
    stream.flush()

    val delta = sent.single().second as StructureDeltaSMSG
    assertEquals(listOf(StructureDeltaSMSG.Damage(1L, 500, 50)), delta.damaged)
    assertEquals(setOf(HOLDER), sent.single().first.toSet())
  }

  @Test
  fun `a piece is never a static entity, a station still is`() {
    column += entry(1L, StaticEntityKind.STRUCTURE_WALL)
    column += entry(3L, StaticEntityKind.WORKBENCH)

    val sites = PlayerStructureSource(structures, kinds, catalogue).sitesIn(ChunkPos(0, 0, 0))

    assertEquals(listOf(StaticEntityKind.WORKBENCH), sites.map { it.kind })
  }

  private fun entry(id: Long, kind: StaticEntityKind, yaw: Float = 0f, buildSeconds: Float = 0f): StructureEntry {
    return StructureEntry(
      id = id,
      kind = kind,
      ownerMasterId = 5L,
      ownerAccountId = 6L,
      position = Vec3L(3, 4, 10),
      yaw = yaw,
      totalBuildSeconds = buildSeconds,
      remainingBuildSeconds = buildSeconds
    )
  }

  private companion object {
    const val ACCOUNT = 11L
    const val HOLDER = 12L
  }
}
