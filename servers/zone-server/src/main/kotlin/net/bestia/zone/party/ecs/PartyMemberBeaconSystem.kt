package net.bestia.zone.party.ecs

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.identity.ecs.PartyMembership
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component as SpringComponent

/**
 * Keeps every [PartyMemberBeacon] current: where its entity stands, and which party members hear it.
 *
 * A beacon is only sent when it changes, so a member coming online would not hear of entities standing still. A
 * beacon whose audience gains somebody is therefore sent again.
 */
@SpringComponent
class PartyMemberBeaconSystem(
  private val sessions: ConnectionInfoService,
) : System {
  override val phase = Phase.UPKEEP

  override val schedule: Schedule = Schedule.EverySeconds(1f)

  override val reads: ComponentClassSet = setOf(
    Master::class, OwnedBestia::class, PartyMembership::class, Account::class, Position::class,
  )

  override val writes: ComponentClassSet = setOf(PartyMemberBeacon::class)

  override fun update(world: World, deltaTime: Float) {
    val audienceByMaster = partyAudienceByMaster(world)

    world.query(PartyMemberBeacon::class, Master::class, Position::class).each {
      val masterId = get<Master>().masterId
      get<PartyMemberBeacon>().update(get<Position>().toVec3L(), masterId, audienceByMaster[masterId].orEmpty())
    }

    world.query(PartyMemberBeacon::class, OwnedBestia::class, Position::class).each {
      val masterId = get<OwnedBestia>().masterId
      get<PartyMemberBeacon>().update(get<Position>().toVec3L(), masterId, audienceByMaster[masterId].orEmpty())
    }
  }

  /** For each master being played in a party: the other members being played. */
  private fun partyAudienceByMaster(world: World): Map<Long, Set<AccountId>> {
    val audiences = HashMap<Long, Set<AccountId>>()
    world.query(Master::class, PartyMembership::class, Account::class).each {
      val owner = get<Account>().accountId
      val masterId = get<Master>().masterId
      if (!sessions.isPlaying(owner, masterId)) return@each

      audiences[masterId] = get<PartyMembership>().members
        .filter { it.accountId != owner && sessions.isPlayingAnywhere(it.accountId, it.masterId) }
        .mapTo(HashSet()) { it.accountId }
    }

    return audiences
  }
}
