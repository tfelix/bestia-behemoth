package net.bestia.zone.blackboard.transport

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ai.domain.bestia.HandoverBoard
import net.bestia.zone.blackboard.BlackboardInteraction
import net.bestia.zone.blackboard.BoardTowns
import net.bestia.zone.blackboard.ecs.Blackboard
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.script.ScriptArgKeys
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BestiaCrateHandoverTest {

  private val world = testWorld()
  private val homeBoard = board(Vec3L(0, 0, 0))
  private val awayBoard = board(Vec3L(5_000, 0, 0))
  private val farAwayBoard = board(Vec3L(5_400, 0, 0))

  private val transports = mockk<OpenTransports> {
    every { destinationOf(CRATE) } returns AWAY
    every { destinationOf(OTHER_CRATE) } returns null
  }
  private val towns = mockk<BoardTowns> { every { settlementAt(any()) } answers { if (firstArg<Vec3L>().x >= 4_000) AWAY else HOME } }
  private val boards = mockk<BlackboardInteraction>(relaxed = true)
  private val handover = BestiaCrateHandover(
    transports, mockk { every { idOf(TransportCommissions.CRATE) } returns CRATE_ITEM }, towns, boards,
  )

  @Test
  fun `a bestia carrying a crate into its town is sent to the nearest board there`() {
    val bestia = bestia(Vec3L(5_300, 0, 0), CRATE)

    assertEquals(HandoverBoard(farAwayBoard, Vec3L(5_400, 0, 0)), handover.boardFor(world, bestia))
  }

  @Test
  fun `a bestia in another town, or with no running job behind its crate, has nothing to hand over`() {
    assertNull(handover.boardFor(world, bestia(Vec3L(100, 0, 0), CRATE)))
    assertNull(handover.boardFor(world, bestia(Vec3L(5_000, 0, 0), OTHER_CRATE)))
  }

  @Test
  fun `handing over is the board's own deliver click`() {
    val bestia = bestia(Vec3L(5_000, 0, 0), CRATE)

    handover.handOver(world, bestia, HandoverBoard(awayBoard, Vec3L(5_000, 0, 0)))

    verify { boards.interact(world, bestia, awayBoard, match { it.text(ScriptArgKeys.ACTION) == "deliver" }) }
  }

  private fun board(at: Vec3L): Long = world.createEntity { id ->
    add(id, Blackboard(structureId = null))
    add(id, Position.fromVec3(at))
  }

  private fun bestia(at: Vec3L, crate: Long): Long = world.createEntity { id ->
    add(id, OwnedBestia(masterId = 5, playerBestiaId = 77))
    add(id, Position.fromVec3(at))
    add(id, Inventory(mutableListOf(Inventory.Item(CRATE_ITEM, amount = 1, uniqueId = crate, stackable = false))))
  }

  private companion object {
    const val CRATE_ITEM = 820L
    const val CRATE = 900L
    const val OTHER_CRATE = 901L
    const val HOME = 1
    const val AWAY = 2
  }
}
