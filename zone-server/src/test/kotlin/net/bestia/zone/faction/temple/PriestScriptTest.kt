package net.bestia.zone.faction.temple

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.observe.DeedFact
import net.bestia.zone.entity.observe.DeedObserver
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.script.ScriptArgKeys
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PriestScriptTest {

  private val world = testWorld()
  private val temples = TempleRegistry(mockk(relaxed = true), mockk<AsyncJobExecutor>(relaxed = true))
  private val templeId = world.createEntity { id -> add(id, StandingTemple(40L)) }
  private val sites = mockk<TempleSites> { every { templeEntityOf(any(), 40L) } returns templeId }
  private val siege = mockk<TempleSiege> {
    every { nextStepCoins(40L) } returns 500L
    every { fortify(any(), any(), any()) } returns null
  }
  private val statusEffects = mockk<StatusEffectService>(relaxed = true)
  private val deeds = mockk<DeedObserver>(relaxed = true)
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val script = PriestScript(temples, sites, siege, statusEffects, listOf(deeds), out)

  private val priest = world.createEntity { id ->
    add(id, Position.fromVec3(HERE))
    add(id, TempleNpc(40L, TempleNpc.Role.PRIEST))
  }

  init {
    temples.put(Temple(40L, Faction.ETERNITY, 4, HERE, 5L, Instant.EPOCH, Instant.EPOCH, standing = true))
  }

  @Test
  fun `a member gets the priest's window, and speaking to the priest counts for a quest`() {
    val member = visitor(Faction.ETERNITY)

    assertNull(script.onInteract(world, member, priest))

    verify { deeds.onDeed(world, DeedFact(member, DeedFact.Deed.TALKED_TO, WorldTarget.temple(40L))) }
    verify { out.sendToPlayer(ACCOUNT, TemplePriestSMSG(priest, 0, 0, 500L)) }
  }

  @Test
  fun `a member prays for a blessing and pays for the fortification at the priest`() {
    val member = visitor(Faction.ETERNITY)

    script.onInteract(world, member, priest, ScriptArgs.of(ScriptArgKeys.ACTION to PriestScript.BLESS))
    script.onInteract(world, member, priest, ScriptArgs.of(ScriptArgKeys.ACTION to PriestScript.FORTIFY))

    verify { statusEffects.applyEffect(world, member, StatusEffectId.ETERNITY_BLESSING, level = 1) }
    verify { siege.fortify(world, member, templeId) }
  }

  @Test
  fun `a novitiate or a rival only speaks to the priest`() {
    val rival = visitor(Faction.CHAOS)

    assertNull(script.onInteract(world, rival, priest, ScriptArgs.of(ScriptArgKeys.ACTION to PriestScript.FORTIFY)))

    verify { deeds.onDeed(world, DeedFact(rival, DeedFact.Deed.TALKED_TO, WorldTarget.temple(40L))) }
    verify(exactly = 0) { siege.fortify(any(), any(), any()) }
    verify(exactly = 0) { out.sendToPlayer(any(), any<TemplePriestSMSG>()) }
  }

  @Test
  fun `the priest speaks only to who stands near`() {
    val member = visitor(Faction.ETERNITY, at = HERE + Vec3L(30, 0, 0))

    assertEquals(OpError.TALK_OUT_OF_RANGE, script.onInteract(world, member, priest))
  }

  private fun visitor(faction: Faction, at: Vec3L = HERE + Vec3L(2, 0, 0)): EntityId {
    return world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, Account(ACCOUNT))
      add(id, FactionMembership(faction))
    }
  }

  private companion object {
    val HERE = Vec3L(100, 200, 30)
    const val ACCOUNT = 7L
  }
}
