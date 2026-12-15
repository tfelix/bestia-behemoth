package net.bestia.zone.casting.scripts.master

import net.bestia.zone.battle.status.StatusEffectId
import org.springframework.stereotype.Component

/** Mirage Dance (`M_MIRAGE_DANCE` in `skills.yml`): a song for more FLEE. */
@Component
class MirageDance : Song(StatusEffectId.SONG_MIRAGE_DANCE)
