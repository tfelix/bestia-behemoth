package net.bestia.zone.honor

import net.bestia.worldgen.core.Faction
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.GuildMembership
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Whether two masters are sworn to rival Orders, which changes what a kill between them costs.
 *
 * Guild mates are never rivals. Chaos and Eternity always oppose each other; the Circle opposes the Order the
 * week's Reading names, and nobody without one.
 */
@Component
class FactionRivalry(
  private val reading: CircleReading? = null,
) {

  fun areOpposing(world: World, master: EntityId, other: EntityId): Boolean {
    val own = world.get(master, FactionMembership::class)?.faction ?: return false
    val theirs = world.get(other, FactionMembership::class)?.faction ?: return false
    if (areGuildMates(world, master, other)) {
      return false
    }

    return opposes(own, theirs)
  }

  fun opposes(own: Faction, theirs: Faction): Boolean {
    if (own.opposite == theirs) {
      return true
    }
    val opposedByCircle = reading?.opposedByCircle() ?: return false

    return (own == Faction.CIRCLE && theirs == opposedByCircle) || (theirs == Faction.CIRCLE && own == opposedByCircle)
  }

  private fun areGuildMates(world: World, master: EntityId, other: EntityId): Boolean {
    val guild = world.get(master, GuildMembership::class)?.guildId ?: return false

    return guild == world.get(other, GuildMembership::class)?.guildId
  }

  companion object {
    val READS: ComponentClassSet = setOf(FactionMembership::class, GuildMembership::class)
  }
}
