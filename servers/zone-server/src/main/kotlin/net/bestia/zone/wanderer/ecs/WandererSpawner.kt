package net.bestia.zone.wanderer.ecs

import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.WardProtected
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.townsfolk.ecs.TownsfolkBody
import net.bestia.zone.townsfolk.ecs.TownsfolkVisual
import net.bestia.zone.util.EntityId
import net.bestia.zone.wanderer.WandererCharacter
import org.springframework.stereotype.Component

/** Gives a written character a body. Never persisted: the company's state says where the next one stands. */
@Component
class WandererSpawner(
  private val bestias: BestiaCatalogue,
  private val spawner: BestiaEntitySpawner,
  private val statusEffects: StatusEffectService,
) {

  fun spawn(world: World, companyId: String, character: WandererCharacter, at: Vec3L): EntityId {
    val id = spawner.spawnMob(
      world,
      bestiaId = bestias.byIdentifier(SPECIES).id,
      pos = at,
      level = character.level,
      persistent = false,
      // A townsperson's visual, so the client shows the name and offers to talk. Real looks replace it later.
      visual = TownsfolkVisual(character.name, TownsfolkBody.ADULT),
    )
    world.add(id, Wanderer(companyId, character.id))
    world.add(id, WardProtected)
    if (!character.mortal) statusEffects.applyEffect(world, id, StatusEffectId.INVULNERABLE, level = 1)

    return id
  }

  private companion object {
    const val SPECIES = "wanderer"
  }
}
