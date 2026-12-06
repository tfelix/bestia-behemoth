package net.bestia.zone.casting.scripts.master

import net.bestia.zone.battle.status.StatusEffectId
import org.springframework.stereotype.Component

/** War March (`M_WAR_MARCH` in `skills.yml`): a song for faster feet and swings. */
@Component
class WarMarch : Song(StatusEffectId.SONG_WAR_MARCH)
