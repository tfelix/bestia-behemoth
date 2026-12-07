package net.bestia.zone.guild

import net.bestia.zone.guild.persistence.GuildMemberRepository
import net.bestia.zone.quest.QuestCrews
import org.springframework.stereotype.Component

@Component
class GuildQuestCrews(private val members: GuildMemberRepository) : QuestCrews {

  override fun crewOf(masterId: Long): Long? {
    return members.findGuildIdOfMaster(masterId)
  }
}
