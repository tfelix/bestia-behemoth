package net.bestia.zone.casting.scripts.master

import net.bestia.zone.battle.status.StatusEffectId
import org.springframework.stereotype.Component

/** Wanderer's Tune (`M_WANDERERS_TUNE` in `skills.yml`): a long song for less stamina drain. */
@Component
class WanderersTune : Song(StatusEffectId.SONG_WANDERERS_TUNE)
