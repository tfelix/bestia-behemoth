package net.bestia.zone.faction.skill

import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.SkillContext
import org.springframework.stereotype.Component

/** Temper (`skills.yml` FACTION_TEMPER), the Order of the Circle's rite: holds a rift still at its gate. */
@Component
class FactionTemper(losService: LineOfSightService) : RiftRite(losService) {

  override fun execute(ctx: SkillContext): Damage? {
    ctx.targetEntityId?.let { ctx.world.temperRift(it) }
    return null
  }
}
