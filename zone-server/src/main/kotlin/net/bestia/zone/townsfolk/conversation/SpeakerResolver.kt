package net.bestia.zone.townsfolk.conversation

import net.bestia.worldgen.pop.BusinessCatalogue
import net.bestia.worldgen.pop.Households
import net.bestia.worldgen.pop.Kinship
import net.bestia.zone.economy.shop.Merchant
import net.bestia.zone.economy.shop.MerchantDirectory
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.townsfolk.ecs.HouseholdPlacement
import net.bestia.zone.townsfolk.ecs.Townsfolk
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import net.bestia.zone.townsfolk.ecs.TownsfolkNaming
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.stereotype.Service

/**
 * An entity, as the person standing in for it.
 *
 * Everything here is derived from `Townsfolk.identity` rather than from the entity, which is the whole
 * reason that component exists: townsfolk are built when a player comes near and destroyed when everyone
 * leaves, so the baker you spoke to this morning is a different entity by the afternoon and would
 * otherwise be a different person.
 */
@Service
class SpeakerResolver(
  private val world: WorldView,
  private val sites: SettlementSiteIndex,
  private val placement: HouseholdPlacement,
  private val naming: TownsfolkNaming,
) : MerchantDirectory {

  override fun merchantOf(entityId: EntityId): Merchant? {
    return of(entityId)?.merchant
  }

  /** @return null for anything that is not a townsperson, which is most entities. */
  fun of(entityId: EntityId): Speaker? {
    val identity = world.read { get(entityId, Townsfolk::class)?.identity } ?: return null

    return of(entityId, identity)
  }

  /** For a caller already on the tick, which has read [identity] itself. */
  fun of(entityId: EntityId, identity: Long): Speaker? {
    val settlement = TownsfolkIdentity.settlementOf(identity)
    val household = TownsfolkIdentity.householdOf(identity)
    val member = TownsfolkIdentity.memberOf(identity)

    val summary = sites.siteOf(settlement)?.population ?: return null
    if (household !in 0 until summary.householdCount) return null

    val expanded = Households.one(summary, household)
    val person = expanded.members.getOrNull(member) ?: return null

    val seed = naming.seedOf(identity)

    return Speaker(
      entityId = entityId,
      identity = identity,
      settlement = settlement,
      household = household,
      name = naming.nameOf(identity),
      occupation = placement.occupationFor(expanded, person, settlement),
      // A child keeps no trade whatever the household does, exactly as `occupationFor` decides.
      business = expanded.business
        .takeIf { it >= 0 && person.kinship != Kinship.CHILD }
        ?.let { BusinessCatalogue.ALL[it].id },
      member = person,
      seed = seed,
      dayOffsetMinutes = placement.dayOffsetOf(settlement, household, member),
    )
  }
}
