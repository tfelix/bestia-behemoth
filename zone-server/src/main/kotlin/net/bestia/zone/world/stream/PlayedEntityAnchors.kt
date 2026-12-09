package net.bestia.zone.world.stream

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component

/** The anchors of the accounts this node simulates: the entity each one plays, master or bestia. */
@Component
class PlayedEntityAnchors : StreamAnchors {

  override val reads: ComponentClassSet = setOf(Position::class, Account::class, ActivePlayer::class)

  override fun positions(world: World): Map<AccountId, Vec3L> {
    val positions = HashMap<AccountId, Vec3L>()
    world.query(Position::class, Account::class, ActivePlayer::class).each {
      positions[get<Account>().accountId] = get<Position>().toVec3L()
    }

    return positions
  }
}
