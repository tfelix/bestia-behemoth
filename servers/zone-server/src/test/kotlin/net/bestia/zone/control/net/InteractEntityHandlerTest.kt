package net.bestia.zone.control.net

import net.bestia.zone.script.ScriptArgKeys
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.crafting.CraftingService
import net.bestia.zone.townsfolk.conversation.TalkService
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.entity.ecs.DeadActionGuard
import net.bestia.zone.prop.ecs.construction.Building
import net.bestia.zone.prop.ecs.construction.ConstructionSite
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.townsfolk.ecs.Townsfolk
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.SMSG
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.ecs.core.World
import net.bestia.zone.script.EntityScript
import net.bestia.zone.script.EntityScriptRegistry
import net.bestia.zone.script.ecs.ScriptComponent
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.prop.PropReach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import net.bestia.zone.ecs.core.EcsWorld

/**
 * What a click means is decided by what was clicked, so these are the branches rather than the message.
 */
class InteractEntityHandlerTest {

  private val accountId = 1L
  private val standingAt = Vec3L(50, 50, 32)

  private lateinit var world: EcsWorld
  private lateinit var messages: OutMessageProcessor
  private lateinit var crafting: CraftingService
  private lateinit var talk: TalkService
  private lateinit var hallInteraction: PropInteraction
  private lateinit var chestInteraction: PropInteraction
  private lateinit var script: RecordingScript

  private lateinit var handler: InteractEntityHandler
  private var actor: EntityId = 0L

  @BeforeEach
  fun setUp() {
    world = testWorld()
    messages = mockk(relaxed = true)
    crafting = mockk(relaxed = true)
    talk = mockk(relaxed = true)
    hallInteraction = mockk(relaxed = true)
    every { hallInteraction.kind } returns StaticEntityKind.AUCTION_HOUSE
    every { hallInteraction.interact(any(), any(), any(), any()) } returns null
    chestInteraction = mockk(relaxed = true)
    every { chestInteraction.kind } returns StaticEntityKind.CHEST
    every { chestInteraction.interact(any(), any(), any(), any()) } returns null
    script = RecordingScript()

    actor = world.createEntity { id ->
      add(id, Position.fromVec3(standingAt))
      add(id, Account(accountId))
    }

    val connectionInfoService = ConnectionInfoService()
    connectionInfoService.activateSession(accountId, masterId = 1L, masterEntityId = actor)

    handler = InteractEntityHandler(
      connectionInfoService = connectionInfoService,
      deadActionGuard = DeadActionGuard(),
      talkService = talk,
      crafting = crafting,
      outMessageProcessor = messages,
      scripts = EntityScriptRegistry(listOf(script)),
      propInteractions = listOf(hallInteraction, chestInteraction),
      propReach = PropReach(mockk { every { config.voxelSize } returns 1.0 }),
    )
  }

  @Test
  fun `clicking an entity with a script runs it`() {
    val scripted = world.createEntity { id ->
      add(id, Position.fromVec3(standingAt))
      add(id, ScriptComponent(RecordingScript::class.simpleName!!))
    }

    handler.handle(world, interactWith(scripted))

    assertEquals(listOf(actor to scripted), script.clicks)
  }

  /** The ward stone carries a script id that no [EntityScript] answers to. */
  @Test
  fun `a script id without a script falls through to the other branches`() {
    val hall = world.createEntity { id ->
      add(id, PropPose(standingAt, yaw = 0f))
      add(id, StaticVisual(StaticEntityKind.AUCTION_HOUSE, variant = 0, heightDm = 40))
      add(id, ScriptComponent("master_spawn_ward"))
    }

    handler.handle(world, interactWith(hall))

    verify(exactly = 1) { hallInteraction.interact(any(), actor, hall, any()) }
  }

  /** `TalkService` decides whether they can hear you and what they say; all the handler owes is the call. */
  @Test
  fun `clicking a townsperson speaks to them`() {
    val villager = world.createEntity { id ->
      add(id, Position.fromVec3(standingAt))
      add(id, Townsfolk(identity = 1L))
    }

    handler.handle(world, interactWith(villager))

    verify { talk.open(accountId, actor, villager) }
  }

  @Test
  fun `and clicking something that is nobody does not`() {
    val scenery = world.createEntity { id -> add(id, Position.fromVec3(standingAt)) }

    handler.handle(world, interactWith(scenery))

    verify(exactly = 0) { talk.open(any(), any(), any()) }
  }

  @Test
  fun `clicking a site in reach starts building it`() {
    val site = spawnSite(at = standingAt)

    handler.handle(world, interactWith(site))

    assertEquals(site, world.get(actor, Building::class)?.siteEntityId)
  }

  @Test
  fun `clicking the site being built stops`() {
    val site = spawnSite(at = standingAt)

    handler.handle(world, interactWith(site))
    handler.handle(world, interactWith(site))

    assertNull(world.get(actor, Building::class), "a second click is how you stop")
  }

  @Test
  fun `clicking a second site switches to it`() {
    val first = spawnSite(at = standingAt)
    val second = spawnSite(at = standingAt)

    handler.handle(world, interactWith(first))
    handler.handle(world, interactWith(second))

    assertEquals(second, world.get(actor, Building::class)?.siteEntityId)
  }

  @Test
  fun `a site out of reach is refused with something the player can read`() {
    val site = spawnSite(at = Vec3L(standingAt.x + 20, standingAt.y, standingAt.z))

    handler.handle(world, interactWith(site))

    assertNull(world.get(actor, Building::class))

    val sent = slot<SMSG>()
    verify { messages.sendToPlayer(accountId, capture<SMSG>(sent)) }
    assertEquals(OpError.BUILD_OUT_OF_RANGE, (sent.captured as OperationErrorSMSG).code)
  }

  @Test
  fun `clicking a finished station opens its crafting window`() {
    val workbench = world.createEntity { id ->
      add(id, PropPose(standingAt, yaw = 0f))
      add(id, StaticVisual(StaticEntityKind.WORKBENCH, variant = 0, heightDm = 40))
      add(id, PlayerStructureIdentity(7L, ownerAccountId = 70L, ownerMasterId = 1L))
    }

    handler.handle(world, interactWith(workbench))

    verify { crafting.openAtStructure(world, actor, actor, 7L, stationEntityId = workbench) }
  }

  @Test
  fun `clicking a chest opens the chest, not a crafting window`() {
    val chest = world.createEntity { id ->
      add(id, PropPose(standingAt, yaw = 0f))
      add(id, StaticVisual(StaticEntityKind.CHEST, variant = 0, heightDm = 8))
      add(id, PlayerStructureIdentity(8L, ownerAccountId = accountId, ownerMasterId = 1L))
    }

    handler.handle(world, interactWith(chest))

    verify { chestInteraction.interact(any(), actor, chest, any()) }
    verify(exactly = 0) { crafting.openAtStructure(any(), any(), any(), any(), any()) }
  }

  @Test
  fun `clicking a prop hands it to the interaction for its kind`() {
    val hall = spawnProp(StaticEntityKind.AUCTION_HOUSE)
    val tree = spawnProp(StaticEntityKind.TREE)

    handler.handle(world, interactWith(hall))
    handler.handle(world, interactWith(tree))

    verify(exactly = 1) { hallInteraction.interact(any(), actor, hall, any()) }
    verify(exactly = 0) { hallInteraction.interact(any(), any(), tree, any()) }
  }

  @Test
  fun `a prop out of reach is refused before its interaction hears of the click`() {
    val hall = spawnProp(StaticEntityKind.AUCTION_HOUSE, at = Vec3L(standingAt.x + 20, standingAt.y, standingAt.z))

    handler.handle(world, interactWith(hall))

    verify(exactly = 0) { hallInteraction.interact(any(), any(), any(), any()) }
    verify { messages.sendToPlayer(accountId, OperationErrorSMSG(OpError.TALK_OUT_OF_RANGE)) }
  }

  @Test
  fun `a prop with a reach of its own judges the click itself`() {
    every { hallInteraction.checksReachItself } returns true
    val hall = spawnProp(StaticEntityKind.AUCTION_HOUSE, at = Vec3L(standingAt.x + 20, standingAt.y, standingAt.z))

    handler.handle(world, interactWith(hall))

    verify { hallInteraction.interact(any(), actor, hall, any()) }
  }

  @Test
  fun `what the player chose before the click reaches the interaction`() {
    val hall = spawnProp(StaticEntityKind.AUCTION_HOUSE)
    val chosen = ScriptArgs.of("questId" to 7L)

    handler.handle(world, InteractEntityCMSG(playerId = accountId, targetEntityId = hall, args = chosen))

    verify { hallInteraction.interact(any(), actor, hall, chosen) }
  }

  @Test
  fun `an id that names nothing is ignored rather than answered`() {
    handler.handle(world, interactWith(999_999L))

    verify(exactly = 0) { messages.sendToPlayer(any(), any<SMSG>()) }
  }

  private fun spawnSite(at: Vec3L): EntityId {
    return world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(
        id,
        ConstructionSite(
          kind = StaticEntityKind.WORKBENCH,
          ownerMasterId = 1L,
          structureId = 7L,
          yaw = 0f,
          totalSeconds = 20f
        )
      )
    }
  }

  private fun spawnProp(kind: StaticEntityKind, at: Vec3L = standingAt): EntityId {
    return world.createEntity { id ->
      add(id, PropPose(at, yaw = 0f))
      add(id, StaticVisual(kind, variant = 0, heightDm = 40))
    }
  }

  private fun interactWith(targetEntityId: EntityId): InteractEntityCMSG {
    return InteractEntityCMSG(playerId = accountId, targetEntityId = targetEntityId, args = ScriptArgs.EMPTY)
  }

  class RecordingScript : EntityScript {
    val clicks = mutableListOf<Pair<EntityId, EntityId>>()

    override fun onInteract(world: World, actorId: EntityId, entityId: EntityId): OpError? {
      clicks += actorId to entityId
      return null
    }
  }
}
