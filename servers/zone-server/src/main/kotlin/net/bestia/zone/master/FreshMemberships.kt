package net.bestia.zone.master

import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.ecs.core.World
import net.bestia.zone.guild.GuildMemberships
import net.bestia.zone.identity.ecs.GuildMembership
import net.bestia.zone.identity.ecs.PartyMembership
import net.bestia.zone.party.membership
import net.bestia.zone.util.EntityId
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Party and guild of a master as the database has them. A party or guild change only reaches a body that a
 * session plays, so a master picked up as it stands in the world may carry memberships that are out of date.
 */
@Component
class FreshMemberships(
  private val masters: MasterRepository,
  private val guildMemberships: GuildMemberships,
) {

  @Transactional(readOnly = true)
  fun of(masterId: Long): Read? {
    return masters.findByIdOrNull(masterId)?.let { of(it) }
  }

  /** Inside the caller's transaction: the party is a lazy relation. */
  fun of(master: Master): Read {
    return Read(master.party?.membership(), guildMemberships.of(master.id))
  }

  class Read(
    private val party: PartyMembership?,
    private val guild: GuildMembership?,
  ) {

    fun putOn(world: World, masterEntityId: EntityId) {
      if (party != null) world.add(masterEntityId, party) else world.remove(masterEntityId, PartyMembership::class)
      if (guild != null) world.add(masterEntityId, guild) else world.remove(masterEntityId, GuildMembership::class)
    }
  }
}
