package net.bestia.zone.faction.skill

import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.RiftSeedRites
import net.bestia.zone.casting.SkillContext
import org.springframework.stereotype.Component

/** Quicken the Seed (`skills.yml` FACTION_QUICKEN_THE_SEED), Chaos's rank 5 rite: the rift seed opens at once. */
@Component
class FactionQuickenTheSeed(seeds: RiftSeedRites) : SeedRite(seeds) {

  override fun execute(ctx: SkillContext): Damage? {
    ctx.world.quickenRiftSeed()
    return null
  }
}
