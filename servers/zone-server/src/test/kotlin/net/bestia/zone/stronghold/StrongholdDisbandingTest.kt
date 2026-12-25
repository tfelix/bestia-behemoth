package net.bestia.zone.stronghold

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.worldgen.stronghold.EmpyriteSeed
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.ecs.GuildOwned
import net.bestia.zone.item.container.ItemHolder
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.message.AnnouncementSMSG
import net.bestia.zone.message.AnnouncementSMSG.Announcement
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.stronghold.ecs.Empyrite
import net.bestia.zone.stronghold.persistence.StrongholdRecord.State
import net.bestia.zone.guild.GuildService
import net.bestia.zone.item.persistence.GuildStorageRepository
import org.junit.jupiter.api.Test
import java.time.Instant.EPOCH
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StrongholdDisbandingTest {

  private val world = testWorld()
  private val seed = EmpyriteSeed(rank = STANDING_RANK, x = 1_000.0, y = 1_000.0, name = "Hochvein", settlement = -1)
  private val standing = Stronghold(STANDING_RANK, GUILD, State.STANDING, null, EPOCH, EPOCH).copy(
    hasSteward = true, watchers = mapOf(WatcherKind.MELEE to 2), watcherStrength = 3,
  )
  private val site = Stronghold(SITE_RANK, GUILD, State.SITE, 40L, EPOCH, EPOCH)
  private val held = mutableListOf(standing, site)

  private val sites = mockk<EmpyriteSites>(relaxed = true)
  private val stewards = mockk<Stewards>(relaxed = true)
  private val watchers = mockk<Watchers>(relaxed = true)
  private val storages = mockk<GuildStorages>(relaxed = true)
  private val storageRepository = mockk<GuildStorageRepository>(relaxed = true)
  private val storageMail = mockk<GuildStorageMail>(relaxed = true)
  private val jobs = mockk<AsyncJobExecutor>(relaxed = true)
  private val messages = mockk<OutMessageProcessor>(relaxed = true)

  private val disbanding = StrongholdDisbanding(
    strongholds = mockk {
      every { heldBy(GUILD) } answers { held.filter { it.guildId == GUILD } }
      every { put(any()) } answers { held.removeIf { it.rank == firstArg<Stronghold>().rank }; held.add(firstArg()) }
    },
    seeds = mockk { every { awake() } returns listOf(seed) },
    sites = sites,
    stewards = stewards,
    watchers = watchers,
    storages = storages,
    storageRepository = storageRepository,
    storageMail = storageMail,
    asyncJobExecutor = jobs,
    messages = messages,
  )

  @Test
  fun `a standing Stronghold stands empty, its steward and watchers gone, and everyone hears of it`() {
    val empyrite = world.createEntity { id ->
      add(id, Empyrite(STANDING_RANK))
      add(id, GuildOwned(GUILD))
    }

    disbanding.disbanded(world, IRON_WOLVES)

    assertEquals(
      standing.copy(guildId = Stronghold.UNHELD, hasSteward = false, watchers = emptyMap(), watcherStrength = 0),
      held.single { it.rank == STANDING_RANK },
    )
    assertEquals(GuildOwned(Stronghold.UNHELD), world.get(empyrite, GuildOwned::class))
    verify { stewards.dismiss(world, STANDING_RANK) }
    verify { watchers.dismissAll(world, STANDING_RANK) }
    verify {
      messages.sendToAllConnected(AnnouncementSMSG(Announcement.STRONGHOLD_UNHELD, listOf("Iron Wolves", "Hochvein")))
    }
  }

  @Test
  fun `an unfinished site is simply gone, and so is the empty storage`() {
    disbanding.disbanded(world, IRON_WOLVES)

    verify { sites.abandon(world, site) }
    verify { storages.forget(GUILD) }
    verify { jobs.submit(ItemHolder.GuildStorage(GUILD), any()) }
  }

  @Test
  fun `goods put into the storage while the guild disbanded go to the leader`() {
    every { storages.contentsOf(GUILD) } returns Inventory(mutableListOf(Inventory.Item(IRON_ORE, 1)))
    every { jobs.submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() }

    disbanding.disbanded(world, IRON_WOLVES)

    verifyOrder {
      storageMail.post(GUILD, LEADER, "Iron Wolves")
      storageRepository.deleteById(GUILD)
    }
  }

  @Test
  fun `a guild whose storage still holds goods may not disband`() {
    every { storages.contentsOf(GUILD) } returns Inventory(mutableListOf(Inventory.Item(IRON_ORE, 1)))
    assertEquals(OpError.GUILD_DISBAND_STORAGE_NOT_EMPTY, disbanding.refusal(world, GUILD))

    every { storages.contentsOf(GUILD) } returns Inventory(mutableListOf())
    assertNull(disbanding.refusal(world, GUILD))
  }

  private companion object {
    const val GUILD = 1L
    const val LEADER = 7L
    val IRON_WOLVES = GuildService.Disbanded(GUILD, "Iron Wolves", members = emptyList(), leaderMasterId = LEADER)
    const val STANDING_RANK = 2
    const val SITE_RANK = 3
    const val IRON_ORE = 20L
  }
}
