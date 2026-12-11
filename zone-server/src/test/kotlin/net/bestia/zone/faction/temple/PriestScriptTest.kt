package net.bestia.zone.faction.temple

import net.bestia.zone.entity.observe.Deeds
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.entity.observe.DeedFact
import net.bestia.zone.entity.observe.DeedObserver
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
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
  private val bindings = TempleBindings(mockk(relaxed = true), temples, mockk<AsyncJobExecutor>(relaxed = true))
  private val statusEffects = mockk<StatusEffectService>(relaxed = true)
  private val coins = mockk<CoinPayments> { every { pay(any(), any(), any(), any(), any()) } returns true }
  private val deeds = mockk<DeedObserver>(relaxed = true)
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val config = FactionConfig(temples = FactionConfig.Temples(cleanseCoins = 500))
  private val guards = mockk<TempleGuards> {
    every { capOf(any()) } returns 2
    every { hire(any(), any(), any()) } returns null
  }
  private val script = PriestScript(temples, sites, siege, bindings, guards, statusEffects, coins, config, Deeds(listOf(deeds)), out)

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
    verify { out.sendToPlayer(ACCOUNT, TemplePriestSMSG(priest, 0, 0, 500L, boundHere = false, cleanseCoins = 500L, guards = 0, guardCap = 2, guardCoins = 20_000L, insightCoins = 2_500L, lastRitesCoins = 4_000L)) }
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
  fun `a member hires a guard at the priest`() {
    val member = visitor(Faction.ETERNITY)

    script.onInteract(world, member, priest, ScriptArgs.of(ScriptArgKeys.ACTION to PriestScript.HIRE_GUARD))

    verify { guards.hire(world, member, 40L) }
  }

  @Test
  fun `a member binds itself to the temple for free, and gets up before the priest`() {
    val member = visitor(Faction.ETERNITY)

    script.onInteract(world, member, priest, ScriptArgs.of(ScriptArgKeys.ACTION to PriestScript.BIND))

    verify { out.sendToPlayer(ACCOUNT, TemplePriestSMSG(priest, 0, 0, 500L, boundHere = true, cleanseCoins = 500L, guards = 0, guardCap = 2, guardCoins = 20_000L, insightCoins = 2_500L, lastRitesCoins = 4_000L)) }
    assertEquals(Vec3L(108, 198, 30), bindings.respawnPointFor(world, member))
  }

  @Test
  fun `the priest lifts harm for a fee, and asks nothing when there is none`() {
    val member = visitor(Faction.ETERNITY)
    val cleanse = ScriptArgs.of(ScriptArgKeys.ACTION to PriestScript.CLEANSE)

    every { statusEffects.dispellableHarmCount(world, member) } returns 0
    assertEquals(OpError.TEMPLE_NOTHING_TO_CLEANSE, script.onInteract(world, member, priest, cleanse))
    verify(exactly = 0) { coins.pay(any(), any(), any(), any(), any()) }

    every { statusEffects.dispellableHarmCount(world, member) } returns 2
    assertNull(script.onInteract(world, member, priest, cleanse))
    verify { coins.pay(world, member, MASTER_ID, 500L, CoinSource.TEMPLE) }
    verify { statusEffects.cleanse(world, member) }
  }

  @Test
  fun `the priest sells a blessing to who can pay, and gives nothing to who cannot`() {
    val member = visitor(Faction.ETERNITY)

    assertNull(script.onInteract(world, member, priest, ScriptArgs.of(ScriptArgKeys.ACTION to PriestScript.LAST_RITES)))
    verify { coins.pay(world, member, MASTER_ID, 4_000L, CoinSource.TEMPLE) }
    verify { statusEffects.applyEffect(world, member, StatusEffectId.LAST_RITES, level = 1) }

    every { coins.pay(world, member, MASTER_ID, 2_500L, CoinSource.TEMPLE) } returns false
    val insight = ScriptArgs.of(ScriptArgKeys.ACTION to PriestScript.INSIGHT)
    assertEquals(OpError.TEMPLE_CANNOT_AFFORD_BLESSING, script.onInteract(world, member, priest, insight))
    verify(exactly = 0) { statusEffects.applyEffect(world, member, StatusEffectId.PILGRIMS_INSIGHT, any()) }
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
      add(id, Master(masterId = MASTER_ID, name = "Ash"))
      add(id, FactionMembership(faction))
    }
  }

  private companion object {
    val HERE = Vec3L(100, 200, 30)
    const val ACCOUNT = 7L
    const val MASTER_ID = 9L
  }
}
