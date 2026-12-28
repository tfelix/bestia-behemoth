package net.bestia.zone.cluster.harness

import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.SelectActiveEntityProto.SelectActiveEntity
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.guild.GuildService
import net.bestia.zone.identity.ecs.GuildMembership
import net.bestia.zone.identity.ecs.PartyMembership
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.persistence.findByIdentifierOrThrow
import net.bestia.zone.party.PartyService
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import kotlin.reflect.KClass
import kotlin.test.Test

/**
 * A player drives a bestia on the east node while its master stands on the west node. Its party and guild are
 * changed in the east, where it plays, and have to change on the master too: the west node's image of the master
 * replaces the copy in the east again and again.
 */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BorderMembershipTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private var masterId = 0L
  private var master: EntityId = 0L

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    player = PlayerAtTheBorder(world)
    master = player.masterEntityId()
    val west = world.west.bean<ConnectionInfoService>()
    masterId = west.getMasterId(player.accountId)
    val bestia = west.getOwnedEntitiesByMaster(player.accountId, masterId).first().entityId
    player.holdStill(bestia)
    player.putAcrossTheBorder(bestia)
    await().atMost(WAIT).until { world.onTick(world.east) { isAlive(bestia) && !isGhost(bestia) } }

    val select = SelectActiveEntity.newBuilder().setEntityId(bestia)
    world.west.bean<ClientInbound>().received(player.accountId, Envelope.newBuilder().setSelectActiveEntity(select).build())
    await().atMost(WAIT).until { world.east.bean<ConnectionInfoService>().hasActiveSession(player.accountId) }
    await().atMost(WAIT).until { world.onTick(world.east) { isGhost(master) && has(master, Inventory::class) } }
  }

  @AfterAll
  fun stop() {
    runCatching { world.east.bean<PartyService>().leaveParty(player.accountId) }
    runCatching { world.east.bean<GuildService>().disband(player.accountId, GUILD_NAME) }
    world.giveBack()
  }

  @Test
  fun `a party is joined and left on the master too`() {
    val parties = world.east.bean<PartyService>()

    parties.createParty(player.accountId, "from afar")
    awaitOnBothNodes(PartyMembership::class, isMember = true)

    parties.leaveParty(player.accountId)
    awaitOnBothNodes(PartyMembership::class, isMember = false)
  }

  @Test
  fun `a guild is founded and disbanded on the master too, and its seal leaves the master's bag`() {
    val guilds = world.east.bean<GuildService>()
    val seal = giveSeal()

    guilds.found(player.accountId, GUILD_NAME)
    awaitOnBothNodes(GuildMembership::class, isMember = true)
    await().atMost(WAIT).until { !holds(seal, world.west) }

    guilds.disband(player.accountId, GUILD_NAME)
    awaitOnBothNodes(GuildMembership::class, isMember = false)
  }

  /** The master first: only once it has changed does the copy keep the change. */
  private fun awaitOnBothNodes(membership: KClass<out Component>, isMember: Boolean) {
    for (node in listOf(world.west, world.east)) {
      await().atMost(WAIT).until { world.onTick(node) { has(master, membership) } == isMember }
    }
  }

  /** @return the item, which the copy of the master's bag shows as well */
  private fun giveSeal(): Long {
    val seal = world.west.bean<ItemRepository>().findByIdentifierOrThrow(GuildService.FOUNDERS_SEAL)
    world.west.bean<InventoryService>().addItem(masterId, GuildService.FOUNDERS_SEAL, 1)
    world.onTick(world.west) { get(master, Inventory::class)!!.addItem(Inventory.Item(seal.id, amount = 1, weight = seal.weight)) }
    await().atMost(WAIT).until { holds(seal.id, world.east) }

    return seal.id
  }

  private fun holds(itemId: Long, node: ZoneNode): Boolean {
    return world.onTick(node) { get(master, Inventory::class)!!.getItems().any { it.itemId == itemId } }
  }

  private companion object {
    const val GUILD_NAME = "Guild From Afar"
  }
}
