package net.bestia.zone.casting.scripts.master

import net.bestia.zone.battle.status.StatusEffectId
import org.springframework.stereotype.Component

/** Battle Hymn (`M_BATTLE_HYMN` in `skills.yml`): a song for more ATK and MATK. */
@Component
class BattleHymn : Song(StatusEffectId.SONG_BATTLE_HYMN)
