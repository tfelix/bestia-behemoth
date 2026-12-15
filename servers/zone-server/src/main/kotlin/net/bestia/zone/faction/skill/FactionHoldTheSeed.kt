package net.bestia.zone.faction.skill

import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.RiftSeedRites
import net.bestia.zone.casting.SkillContext
import org.springframework.stereotype.Component

/** Hold the Seed (`skills.yml` FACTION_HOLD_THE_SEED), the Circle's rank 5 rite: the rift seed's clock stops. */
@Component
class FactionHoldTheSeed(seeds: RiftSeedRites) : SeedRite(seeds) {

  override fun execute(ctx: SkillContext): Damage? {
    ctx.world.holdRiftSeed()
    return null
  }
}
