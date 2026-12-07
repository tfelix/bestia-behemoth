package net.bestia.zone.guild

import net.bestia.zone.guild.persistence.GuildRepository
import net.bestia.zone.world.WorldScopedData
import org.springframework.stereotype.Component

/** A new world has a new history, without the old houses. The guilds keep the arms they bore. */
@Component
class GuildHouseWipe(private val guilds: GuildRepository) : WorldScopedData {

  override fun wipe() {
    guilds.forgetHouses()
  }
}
