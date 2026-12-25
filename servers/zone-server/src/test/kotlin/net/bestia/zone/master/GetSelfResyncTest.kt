package net.bestia.zone.master

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.bestia.BestiaOrigin
import net.bestia.zone.battle.ecs.exp.Exp
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.ecs.status.BaseStatusValues
import net.bestia.zone.battle.ecs.status.OwnerCombatStats
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.battle.status.StatusValues as Attributes
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.battle.ecs.status.SkillPoints
import net.bestia.zone.battle.ecs.status.Stamina
import net.bestia.zone.battle.ecs.status.StatusPoints
import net.bestia.zone.battle.ecs.status.StatusValues
import net.bestia.zone.casting.SkillCooldownSMSG
import net.bestia.zone.casting.SkillCooldownService
import net.bestia.zone.casting.ecs.SkillCooldowns
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.sync.Dirtyable
import net.bestia.zone.ecs.core.World
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.aoi.RecordingEntityVisibility
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.place.ecs.Place
import net.bestia.zone.place.ecs.PlaceRef
import net.bestia.zone.item.equip.EquipmentSlots
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.master.net.GetSelfCMSG
import net.bestia.zone.master.net.GetSelfHandler
import net.bestia.zone.message.SelfSMSG
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.account.AvailableBestiaSlotService

/**
 * Pins the resync half of [GetSelfHandler] against a real (system-less) [World], mocking only the
 * session lookup and the outbound processor.
 *
 * Why this matters enough to test: every component below is [Dirtyable] and pushed to the owner on
 * change, but a master spawns with its pools already full and its attributes already settled, so the
 * push at spawn is the *only* one it gets. The client is still loading its game scene at that point
 * and routinely drops it, and nothing ever re-dirties them - which left the HUD showing its scene
 * placeholder values indefinitely.
 */
class GetSelfResyncTest {

  private val accountId = 1L
  private val masterId = 7L

  private val world: EcsWorld = testWorld()
  private val connectionInfoService = mockk<ConnectionInfoService>()
  private val bestiaInfoFactory = mockk<BestiaInfoFactory>()
  private val outMessageProcessor = mockk<OutMessageProcessor>(relaxed = true)
  private val entityVisibility = RecordingEntityVisibility()
  private val bestiaSlots = mockk<AvailableBestiaSlotService> {
    every { getTotalSlotCount(any()) } returns 4
  }

  private val handler = GetSelfHandler(
    outMessageProcessor = outMessageProcessor,
    connectionInfoService = connectionInfoService,
    bestiaInfoFactory = bestiaInfoFactory,
    bestiaSlots = bestiaSlots,
    world = world,
    entityVisibility = entityVisibility,
    partyRosterPublisher = mockk(relaxed = true),
    guildInfoPublisher = mockk(relaxed = true),
    questLogPublisher = mockk(relaxed = true),
    cooldown = GetSelfCooldown(),
    skillCooldowns = SkillCooldownService(messages = outMessageProcessor),
  )

  /** Every owner-only component a selected master carries that its own windows read. */
  private val resyncedComponents: List<KClass<out net.bestia.zone.ecs.core.Component>> = listOf(
    Health::class, Mana::class, Stamina::class, CarryCapacity::class, Exp::class, Level::class,
    StatusValues::class, BaseStatusValues::class, OwnerCombatStats::class, StatusPoints::class, SkillPoints::class,
    Equipment::class, Place::class
  )

  private fun givenSelectedMaster(): EntityId {
    val entityId = world.createEntity { id ->
      add(id, Health(current = 18, max = 18))
      add(id, Mana(current = 28, max = 28))
      add(id, Stamina(current = 27, max = 27))
      add(id, CarryCapacity(current = 0, max = 400))
      add(id, Exp(0, 100))
      add(id, Level(1))
      add(id, StatusValues(9, 9, 9, 9, 9, 9))
      add(id, BaseStatusValues(9, 9, 9, 9, 9, 9))
      add(id, OwnerCombatStats(CombatValues.ofBase(level = 1, base = Attributes(9, 9, 9, 9, 9, 9))))
      add(id, StatusPoints(0))
      add(id, SkillPoints(0))
      add(id, Equipment(availableSlotMask = EquipmentSlots.ALL))
      add(id, Place(PlaceRef("Ironcrag Wood")))
    }

    every { connectionInfoService.getMasterId(accountId) } returns masterId
    every { connectionInfoService.getSelectedMasterEntityId(accountId) } returns entityId
    every { connectionInfoService.getOwnedEntitiesByMaster(accountId, masterId) } returns emptySet()
    every { bestiaInfoFactory.ofMaster(any(), any()) } returns emptyList()

    return entityId
  }

  private fun World.dirtyFlags(id: EntityId): Map<String, Boolean> = run {
    resyncedComponents.associate { type ->
      type.simpleName!! to (get(id, type) as Dirtyable).isDirty()
    }
  }

  private fun World.clearAllDirty(id: EntityId) = run {
    resyncedComponents.forEach { type -> (get(id, type) as Dirtyable).clearDirty() }
  }

  @Test
  fun `getting self re-dirties every owner-only component so it is pushed again`() {
    val entityId = givenSelectedMaster()
    // Simulate the state after the spawn-time push has already been flushed to a client that
    // was not listening yet.
    world.clearAllDirty(entityId)
    world.dirtyFlags(entityId).forEach { (name, dirty) -> assertFalse(dirty, "$name should start clean") }

    handler.handle(GetSelfCMSG(playerId = accountId))

    world.dirtyFlags(entityId).forEach { (name, dirty) ->
      assertTrue(dirty, "$name must be re-dirtied so the client receives it after SelfSMSG")
    }
  }

  /** The client counts cooldowns down itself and starts with none. */
  @Test
  fun `getting self tells which skills still cool down`() {
    val entityId = givenSelectedMaster()
    world.add(entityId, Account(accountId))
    world.add(entityId, SkillCooldowns(mutableMapOf(SKILL_ID to System.currentTimeMillis() + 60_000L)))

    handler.handle(GetSelfCMSG(playerId = accountId))

    verify { outMessageProcessor.sendToPlayer(accountId, match<SkillCooldownSMSG> { it.skillId == SKILL_ID }) }
  }

  @Test
  fun `getting self also asks for everything in view to be announced again`() {
    // The other half of the same race, and the half that made the world look empty. Position, visual and
    // speed are public rather than owner-only, so they travel by snapshot when an entity comes into view -
    // once, while the client was still building its game scene, and never again.
    givenSelectedMaster()

    handler.handle(GetSelfCMSG(playerId = accountId))

    assertEquals(listOf(accountId), entityVisibility.reannounced)
  }

  @Test
  fun `asking again at once is not answered`() {
    givenSelectedMaster()

    repeat(5) { assertTrue(handler.handle(GetSelfCMSG(playerId = accountId))) }

    verify(exactly = 1) { outMessageProcessor.sendToPlayer(accountId, any<SelfSMSG>()) }
    verify(exactly = 1) { bestiaInfoFactory.ofMaster(any(), any()) }
    assertEquals(listOf(accountId), entityVisibility.reannounced)
  }

  @Test
  fun `getting self introduces the master and its bestias wherever they stand`() {
    val masterEntityId = givenSelectedMaster()
    val bestia = SelfSMSG.BestiaInfo(entityId = 55L, playerBestiaId = 5L, mobId = 1, name = null, level = 1, position = Vec3L(0, 0, 0), origin = BestiaOrigin.CAUGHT.toBnet(), originMasterName = "Catcher")
    every { bestiaInfoFactory.ofMaster(any(), any()) } returns listOf(bestia)

    handler.handle(GetSelfCMSG(playerId = accountId))

    assertEquals(listOf(accountId to listOf(masterEntityId, 55L)), entityVisibility.introduced)
  }

  @Test
  fun `a master entity missing a component is resynced without failing`() {
    // Player bestias and future master variants need not carry every component; the resync must
    // skip what is absent rather than throw and take the whole GetSelf response down with it.
    val entityId = world.createEntity { id -> add(id, Health(current = 5, max = 18)) }
    every { connectionInfoService.getMasterId(accountId) } returns masterId
    every { connectionInfoService.getSelectedMasterEntityId(accountId) } returns entityId
    every { connectionInfoService.getOwnedEntitiesByMaster(accountId, masterId) } returns emptySet()
    every { bestiaInfoFactory.ofMaster(any(), any()) } returns emptyList()
    world.read { (get(entityId, Health::class) as Dirtyable).clearDirty() }

    handler.handle(GetSelfCMSG(playerId = accountId))

    assertTrue(world.read { get(entityId, Health::class)!!.isDirty() })
  }

  @Test
  fun `a stale master entity id does not fail the request`() {
    // The session could name an entity that has already been destroyed. Answering GetSelf still
    // matters more than the resync.
    every { connectionInfoService.getMasterId(accountId) } returns masterId
    every { connectionInfoService.getSelectedMasterEntityId(accountId) } returns 999L
    every { connectionInfoService.getOwnedEntitiesByMaster(accountId, masterId) } returns emptySet()
    every { bestiaInfoFactory.ofMaster(any(), any()) } returns emptyList()

    assertTrue(handler.handle(GetSelfCMSG(playerId = accountId)))
  }

  private companion object {
    const val SKILL_ID = 12L
  }
}
