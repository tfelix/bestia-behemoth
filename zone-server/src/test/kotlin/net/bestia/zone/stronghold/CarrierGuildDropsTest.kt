package net.bestia.zone.stronghold

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ai.domain.bestia.GuildStorageDrops.Standing
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.guild.GuildMemberships
import net.bestia.zone.identity.ecs.GuildMembership
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.skill.SkillId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** A carrier of an offline master, whose guild has to be looked up before it can take anything. */
class CarrierGuildDropsTest {

  private val world = testWorld()
  private var nowMs = 0L
  private var membership: GuildMembership? = member(mayDeposit = true)
  private val memberships = mockk<GuildMemberships> { every { of(MASTER) } answers { membership } }
  private val jobs = mockk<AsyncJobExecutor> { every { submit(any(), any()) } answers { secondArg<() -> Unit>()() } }
  private val drops = CarrierGuildDrops(mockk(relaxed = true), mockk(relaxed = true), memberships, mockk(relaxed = true), jobs) { nowMs }

  private val carrier = world.createEntity { id -> add(id, OwnedBestia(masterId = MASTER, playerBestiaId = 1)) }

  private fun member(mayDeposit: Boolean): GuildMembership {
    return GuildMembership(guildId = 3, taxPercent = 0, mayDeposit = mayDeposit, skillLevels = mapOf(SkillId.GUILD_STORAGE.name to 1))
  }

  @Test
  fun `the guild of an offline master is unknown until looked up, then known`() {
    assertEquals(Standing.UNKNOWN, drops.standingOf(world, carrier))
    assertEquals(Standing.ALLOWED, drops.standingOf(world, carrier))
  }

  @Test
  fun `it is looked up once, and again only after a few minutes`() {
    repeat(5) { drops.standingOf(world, carrier) }
    verify(exactly = 1) { memberships.of(MASTER) }

    membership = member(mayDeposit = false)
    nowMs += 6 * 60 * 1000L
    drops.standingOf(world, carrier)

    assertEquals(Standing.REFUSED, drops.standingOf(world, carrier))
  }

  @Test
  fun `a master in no guild is refused`() {
    membership = null
    drops.standingOf(world, carrier)

    assertEquals(Standing.REFUSED, drops.standingOf(world, carrier))
  }

  private companion object {
    const val MASTER = 7L
  }
}
