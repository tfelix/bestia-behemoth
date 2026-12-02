package net.bestia.zone.teleport

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.movement.ecs.Teleporting
import net.bestia.zone.teleport.disturbance.Disturbance
import net.bestia.zone.teleport.disturbance.FarLanding
import net.bestia.zone.world.SafeGround
import net.bestia.zone.world.stream.ChunkService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.hypot
import kotlin.random.Random

class WarpPortalTest {

  private val world = testWorld()
  private val service = SkillTeleportService(mockk(relaxed = true), TeleportItemSettings(), mockk(), mockk(), mockk(), farLanding = null, messages = null)
  private val interaction = WarpPortalInteraction(TeleportItemSettings())

  @Test
  fun `a portal is two linked ends that share their passages`() {
    val caster = world.createEntity { id -> add(id, Position.fromVec3(Vec3L(0, 0, 0))) }
    assertNull(service.openPortal(world, caster, Vec3L(0, 0, 0), Vec3L(1000, 0, 0), passages = 1, seconds = 30, potency = 0))

    val ends = ArrayList<Long>()
    world.query(WarpPortalEnd::class).each { ends += it }
    val here = ends.first { world.get(it, Position::class)!!.toVec3L() == Vec3L(0, 0, 0) }

    val walker = world.createEntity { id -> add(id, Position.fromVec3(Vec3L(1, 0, 0))) }
    assertNull(interaction.interact(world, walker, here))
    assertEquals(Teleporting.Destination.Spot(Vec3L(1002, 0, 0)), world.get(walker, Teleporting::class)!!.destination)

    val second = world.createEntity { id -> add(id, Position.fromVec3(Vec3L(1, 0, 0))) }
    assertEquals(OpError.PORTAL_SPENT, interaction.interact(world, second, here))
  }

  @Test
  fun `a weak cast into a disturbed place opens the far end off the mark and says how far`() {
    val (drifting, messages) = drifting(disturbance = 90)
    val caster = world.createEntity { id -> add(id, Position.fromVec3(Vec3L(0, 0, 0))); add(id, Account(ACCOUNT)) }

    drifting.openPortal(world, caster, Vec3L(0, 0, 0), MARK, passages = 2, seconds = 30, potency = 40)

    val far = farEnd()
    val off = hypot((far.x - MARK.x).toDouble(), (far.y - MARK.y).toDouble())
    assertTrue(off in 5.0..1500.0, "the far end opens off the mark but within the limit, was $off m")
    val told = slot<OperationErrorSMSG>()
    verify { messages.sendToPlayer(ACCOUNT, capture(told)) }
    assertEquals(OpError.PORTAL_OFF_MARK, told.captured.code)
  }

  @Test
  fun `a cast well above the disturbance opens on the mark and says nothing`() {
    val (drifting, messages) = drifting(disturbance = 20)
    val caster = world.createEntity { id -> add(id, Position.fromVec3(Vec3L(0, 0, 0))); add(id, Account(ACCOUNT)) }

    drifting.openPortal(world, caster, Vec3L(0, 0, 0), MARK, passages = 2, seconds = 30, potency = 60)

    assertEquals(MARK, farEnd())
    verify(exactly = 0) { messages.sendToPlayer(any(), any<OperationErrorSMSG>()) }
  }

  /** A service whose world sets [disturbance] against every reach, on flat dry ground. */
  private fun drifting(disturbance: Int): Pair<SkillTeleportService, OutMessageProcessor> {
    val chunks = mockk<ChunkService> {
      every { config.voxelSize } returns 1.0
      every { surfaceElevationAt(any(), any()) } returns null
    }
    val against = mockk<Disturbance> { every { between(any(), any()) } returns disturbance }
    val landing = FarLanding(against, chunks, { it.z }, SafeGround.NONE).apply { random = Random(7) }
    val messages = mockk<OutMessageProcessor>(relaxed = true)

    return SkillTeleportService(mockk(relaxed = true), TeleportItemSettings(), mockk(), mockk(), mockk(), landing, messages) to messages
  }

  private fun farEnd(): Vec3L {
    var far: Vec3L? = null
    world.query(WarpPortalEnd::class).each { id ->
      val at = world.get(id, Position::class)!!.toVec3L()
      if (at != Vec3L(0, 0, 0)) far = at
    }
    return far!!
  }

  @Test
  fun `both ends close when the time is over`() {
    val ticking = testWorld(systems = listOf(WarpPortalSystem()))
    val caster = ticking.createEntity { id -> add(id, Position.fromVec3(Vec3L(0, 0, 0))) }
    service.openPortal(ticking, caster, Vec3L(0, 0, 0), Vec3L(1000, 0, 0), passages = 4, seconds = 2, potency = 0)

    repeat(3) { ticking.tick(1f) }

    var left = 0
    ticking.query(WarpPortalEnd::class).each { left++ }
    assertEquals(0, left)
  }

  private companion object {
    const val ACCOUNT = 42L
    val MARK = Vec3L(8000, 0, 0)
  }
}
