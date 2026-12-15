package net.bestia.zone.pantheon

import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.faction.advantage.AdvantageSystem
import net.bestia.zone.faction.ascendancy.AscendancySystem
import net.bestia.zone.faction.banishment.UnswornSystem
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.HonorStandingSystem
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.metrics.WorldStateSampler
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.util.EntityId
import net.bestia.zone.weather.EnvironmentalExposureSystem
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.TownCovering
import org.springframework.stereotype.Component
import kotlin.math.hypot

/**
 * A master who walks into a town with a tamed bestia of its sacred species is welcomed: the town says so, the
 * priest's blessing comes unasked once a day, and the shops treat them better while they stay.
 */
@Component
class SacredWelcomeSystem(
  private val towns: TownCovering,
  private val patrons: TownPatrons,
  private val blessings: PatronBlessings,
  private val catalogue: BestiaCatalogue,
  private val worldService: WorldService,
  private val out: OutMessageProcessor,
) : System {
  override val phase = Phase.UPKEEP
  override val schedule: Schedule = Schedule.EverySeconds(2f)
  override val after = setOf(
    WorldStateSampler::class, EnvironmentalExposureSystem::class, HonorStandingSystem::class, UnswornSystem::class,
    AscendancySystem::class, AdvantageSystem::class,
  )

  override val reads: ComponentClassSet = setOf(
    Master::class, Account::class, Position::class, OwnedBestia::class, EntityVisual::class
  )
  override val writes: ComponentClassSet = setOf(SacredWelcome::class, StatusEffects::class, IsStatusValueDirty::class)

  override fun update(world: World, deltaTime: Float) {
    val masters = ArrayList<EntityId>()
    world.query(Master::class, Account::class, Position::class).each { masters.add(it) }

    for (master in masters) {
      val at = world.get(master, Position::class)?.toVec3L() ?: continue
      val settlement = towns.settlementAt(at)?.takeIf { hasSacredBeastAlong(world, master, at, it) }
      if (settlement == null) {
        world.remove(master, SacredWelcome::class)
        continue
      }
      if (world.get(master, SacredWelcome::class)?.settlement == settlement) continue

      world.add(master, SacredWelcome(settlement))
      if (blessings.bless(world, master, settlement) != PatronBlessings.Outcome.ALREADY_TODAY) {
        greet(world, master, settlement)
      }
    }
  }

  private fun hasSacredBeastAlong(world: World, master: EntityId, at: Vec3L, settlement: Int): Boolean {
    val sacred = patrons.of(settlement)?.sacredSpecies ?: return false
    val masterId = world.get(master, Master::class)?.masterId ?: return false
    val reach = ALONG_METRES / worldService.config.voxelSize

    return OwnedBestia.ownedBy(world, masterId).any { owned ->
      val species = world.get(owned.entityId, EntityVisual::class)?.id
      val position = world.get(owned.entityId, Position::class)?.toVec3L() ?: return@any false
      species == sacred && hypot((position.x - at.x).toDouble(), (position.y - at.y).toDouble()) <= reach
    }
  }

  private fun greet(world: World, master: EntityId, settlement: Int) {
    val account = world.get(master, Account::class)?.accountId ?: return
    val town = ChronicleNames.placeOf(worldService.generated.world.chronicle, settlement) ?: return
    val sacred = patrons.of(settlement)?.sacredSpecies ?: return
    val species = catalogue.find(sacred)?.identifier?.replace('-', ' ') ?: return

    out.sendToPlayer(account, ChatSMSG(type = ChatType.BROADCAST, text = "The folk of $town bow to your $species."))
  }

  private companion object {
    /** How close the bestia must keep for the town to see it is the master's. */
    const val ALONG_METRES = 20.0
  }
}
