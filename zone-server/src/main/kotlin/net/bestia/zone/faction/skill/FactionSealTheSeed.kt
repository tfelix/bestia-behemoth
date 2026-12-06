package net.bestia.zone.faction.skill

import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.RiftSeedRites
import net.bestia.zone.casting.SkillContext
import org.springframework.stereotype.Component

/** Seal the Seed (`skills.yml` FACTION_SEAL_THE_SEED), Eternity's rank 5 rite: the rift seed ends in a seal stone. */
@Component
class FactionSealTheSeed(seeds: RiftSeedRites) : SeedRite(seeds) {

  override fun execute(ctx: SkillContext): Damage? {
    ctx.world.sealRiftSeed()
    return null
  }
}
