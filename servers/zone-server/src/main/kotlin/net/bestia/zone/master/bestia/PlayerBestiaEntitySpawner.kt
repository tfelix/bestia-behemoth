package net.bestia.zone.master.bestia

import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.movement.ecs.Facing
import net.bestia.zone.party.ecs.PartyMemberBeacon
import net.bestia.zone.crafting.station.StationWorkers
import net.bestia.zone.bestia.BestiaSkillLevel
import net.bestia.zone.item.stat.ItemStatCatalog
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ai.ecs.AiAgentFactory
import net.bestia.zone.ai.profile.AiProfileRegistry
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.ecs.status.BaseStatusValues
import net.bestia.zone.battle.persistence.StatusEffectPersistenceService
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.FormulaDrivenVitals
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.battle.ecs.status.Nature
import net.bestia.zone.battle.ecs.status.OwnerCombatStats
import net.bestia.zone.battle.ecs.status.Stamina
import net.bestia.zone.battle.ecs.status.StatusValues
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.battle.status.ConditionValueCalculator
import net.bestia.zone.item.ecs.WeightLimitCalculator
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.toLiveInventory
import net.bestia.zone.item.ecs.WornGear
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.movement.ecs.Speed
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.BestiaTag
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.battle.ecs.exp.Exp
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.ecs.level.LevelUpExperienceCalculator
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.entity.ecs.Animation
import net.bestia.zone.entity.ecs.Living
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.persistence.EntityEpoch
import net.bestia.zone.persistence.Persistent
import net.bestia.zone.travel.StoredJourney
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import net.bestia.zone.world.anchor.AnchorPriority
import net.bestia.zone.world.anchor.SimulationAnchor
import net.bestia.zone.world.vicinity.Vicinity
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import net.bestia.zone.account.persistence.PlayerBestia
import net.bestia.zone.account.persistence.PlayerBestiaRepository
import net.bestia.zone.account.persistence.StoredVitals
import net.bestia.zone.account.persistence.findByIdOrThrow
import net.bestia.zone.bestia.persistence.findByIdOrThrow
import java.time.Instant

@Component
class PlayerBestiaEntitySpawner(
  private val playerBestiaRepository: PlayerBestiaRepository,
  private val world: WorldView,
  private val connectionInfoService: ConnectionInfoService,
  private val weightLimitCalculator: WeightLimitCalculator,
  private val levelUpExpCalculator: LevelUpExperienceCalculator,
  private val conditionValueCalculator: ConditionValueCalculator,
  private val aiProfileRegistry: AiProfileRegistry,
  private val aiAgentFactory: AiAgentFactory,
  private val statusEffectPersistenceService: StatusEffectPersistenceService,
  private val itemStats: ItemStatCatalog,
  private val stationWorkers: StationWorkers,
  private val worldCells: WorldCells,
  private val ownedCells: OwnedCells,
) {

  /**
   * A [PlayerBestia] with its lazy relations already read, so it can be spawned inside a world scope, which
   * must not query the database.
   */
  class LoadedBestia(
    val row: PlayerBestia,
    val knownSkills: KnownSkills,
    val inventory: Inventory,
    val equipment: Equipment,
    val statusEffects: List<ActiveStatusEffect>,
    /** The pools it comes out of storage with; null for full ones. */
    val vitals: StoredVitals? = null,
  ) {
    val entityId: EntityId
      get() {
        return checkNotNull(row.entityId) { "Player bestia ${row.id} has no entity id" }
      }
  }

  /** Spawns a bestia that comes out of storage with [vitals]. */
  @Transactional(readOnly = true)
  fun spawnPlayerBestia(
    playerBestiaId: PlayerBestiaId,
    vitals: StoredVitals?,
  ): EntityId {
    val playerBestia = playerBestiaRepository.findByIdOrThrow(playerBestiaId)

    return spawnPlayerBestia(playerBestia, vitals)
  }

  /** Spawns a bestia that was just created. One that already existed comes back through [respawnMissing]. */
  fun spawnPlayerBestia(
    playerBestia: PlayerBestia,
    vitals: StoredVitals? = null,
  ): EntityId {
    val loaded = load(playerBestia, vitals)
    val entityId = world.createEntity(loaded.entityId) { id -> addComponents(id, loaded) }

    val accountId = playerBestia.master.account.id
    val playerBestiaId = playerBestia.id
    val masterId = playerBestia.master.id

    LOG.info { "Spawned player bestia $playerBestiaId for account $accountId with entity id: $entityId" }

    connectionInfoService.registerPlayerBestiaEntity(
      accountId = accountId,
      masterId = masterId,
      playerBestiaId = playerBestiaId,
      playerBestiaEntityId = entityId
    )

    return entityId
  }

  @Transactional(readOnly = true)
  fun loadOwnedBy(masterId: Long): List<LoadedBestia> {
    return playerBestiaRepository.findAllByMasterIdAndStoredAtIsNull(masterId).map(::load)
  }

  /**
   * The bestias that stand in [cells] and are not in storage. The cell follows from the saved position, so no
   * writer of a position has to keep a second column right.
   */
  @Transactional(readOnly = true)
  fun loadWithin(cells: CellSet): List<LoadedBestia> {
    val rows = when (cells) {
      CellSet.All -> playerBestiaRepository.findAllByStoredAtIsNull()
      is CellSet.Of -> playerBestiaRepository.findAllById(idsWithin(cells))
    }

    return rows.map(::load)
  }

  private fun idsWithin(cells: CellSet): List<Long> {
    return playerBestiaRepository.findPlacesInWorld()
      .filter { worldCells.of(it.position) in cells }
      .map { it.playerBestiaId }
  }

  /**
   * Spawns each of [bestias] that is not in [world]. A bestia stays in the world when its owner leaves, and the
   * boot brings every one back after a restart; this catches one the boot could not. Checked in the same world
   * scope that spawns, so a bestia still in the world is never doubled.
   *
   * Only a bestia that stands in a cell of this node: "not in this world" says nothing about one that stands
   * elsewhere. It lives on the node of its cell, and spawning it here would make it twice.
   */
  fun respawnMissing(world: World, masterId: Long, bestias: List<LoadedBestia>) {
    val inWorld = OwnedBestia.ownedBy(world, masterId).mapTo(HashSet()) { it.playerBestiaId }

    for (bestia in bestias) {
      // A copy of it here means another node simulates it, whatever its row says.
      if (bestia.row.id in inWorld || !ownedCells.owns(bestia.row.position) || world.isGhost(bestia.entityId)) {
        continue
      }

      val entityId = world.createEntity(bestia.entityId) { id -> addComponents(id, bestia) }
      LOG.info { "Respawned player bestia ${bestia.row.id} of master $masterId with entity id: $entityId" }
    }
  }

  /** Spawns every one of [bestias], whoever's it is, into a [world] that holds none yet. */
  fun spawnAtBoot(world: World, bestias: List<LoadedBestia>) {
    for (bestia in bestias) {
      world.createEntity(bestia.entityId) { id -> addComponents(id, bestia) }
    }
  }

  private fun load(playerBestia: PlayerBestia, vitals: StoredVitals? = null): LoadedBestia {
    val fixedAttackIds = playerBestia.attackLearnLevels()
      .filterValues { it <= playerBestia.level }
      .mapValues { (_, learnLevel) -> BestiaSkillLevel.forLearnLevel(learnLevel) }
    val customAttackIds = playerBestia.learnedSkills.associate { it.skill.id to it.level }

    return LoadedBestia(
      row = playerBestia,
      knownSkills = KnownSkills((fixedAttackIds + customAttackIds).toMutableMap()),
      inventory = playerBestia.container.toLiveInventory(itemStats),
      equipment = buildEquipment(playerBestia),
      statusEffects = playerBestia.entityId?.let(statusEffectPersistenceService::load).orEmpty(),
      vitals = vitals,
    )
  }

  private fun World.addComponents(id: EntityId, loaded: LoadedBestia) {
    val playerBestia = loaded.row

    EntityEpoch.resume(this, id, playerBestia.handoverEpoch)
    add(id, Position.fromVec3(playerBestia.position))

    add(id, Facing())
    add(id, Living)
    add(id, Level(playerBestia.level))
    add(id, Exp(0, levelUpExpCalculator.getRequiredExperience(playerBestia.level)))
    add(id, EntityVisual(VisualKind.BESTIA, playerBestia.bestia.id))
    // A caught bestia keeps the element and the skill power of its species.
    val species = playerBestia.bestia
    add(id, Speed(species.moveSpeed))
    add(
      id,
      Nature(
        species.element, species.size, species.attackPower, kind = species.kind, weight = species.weight,
        leavesBlood = species.leavesBlood
      )
    )
    // Rendered by the same visual as a wild mob, so it gets the same posture channel: an owned bestia left
    // to REST sleeps, and its owner should be able to see that it is asleep.
    add(id, Animation())
    add(id, Account(playerBestia.master.account.id))
    add(id, PartyMemberBeacon())
    add(id, loaded.knownSkills)
    add(id, loaded.inventory)
    add(id, loaded.equipment)
    // Without it no client in range, its owner's included, sees what it wears, nor the light it carries.
    add(id, WornGear())

    // The species' own six, as for a wild one (`BestiaEntitySpawner`).
    val baseStatusValues = BaseStatusValues(
      strength = species.strength,
      intelligence = species.intelligence,
      vitality = species.vitality,
      dexterity = species.dexterity,
      willpower = species.willpower,
      agility = species.agility
    )
    add(id, baseStatusValues)
    add(
      id,
      StatusValues(
        strength = baseStatusValues.strength,
        intelligence = baseStatusValues.intelligence,
        vitality = baseStatusValues.vitality,
        dexterity = baseStatusValues.dexterity,
        willpower = baseStatusValues.willpower,
        agility = baseStatusValues.agility
      )
    )

    // Seeded from base until the first recalc folds in gear; see MasterEntitySpawner.
    val combatValues = CombatValues.ofBase(playerBestia.level, baseStatusValues.toAttributes())
    add(id, CombatStats(combatValues))
    add(id, OwnerCombatStats(combatValues))

    // Formula-driven pools, kept fresh by StatusValueRecalcSystem - which is what the
    // FormulaDrivenVitals marker below opts this entity into.
    val ivs = playerBestia.individualValues
    add(id, ivs)
    val maxHp = conditionValueCalculator.computeMaxHp(playerBestia.level, baseStatusValues.vitality, iv = ivs.hp)
    val maxMana = conditionValueCalculator.computeMaxMana(playerBestia.level, baseStatusValues.intelligence, iv = ivs.mana)
    val maxStamina = conditionValueCalculator.computeMaxStamina(
      playerBestia.level, baseStatusValues.vitality, baseStatusValues.strength, baseStatusValues.willpower, ivs.stamina
    )
    val vitals = loaded.vitals
    add(id, Health(current = vitals?.health?.coerceIn(1, maxHp) ?: maxHp, max = maxHp))
    add(id, Mana(current = vitals?.mana?.coerceIn(0, maxMana) ?: maxMana, max = maxMana))
    add(id, Stamina(current = vitals?.stamina?.coerceIn(0, maxStamina) ?: maxStamina, max = maxStamina))
    add(id, FormulaDrivenVitals)

    // Recalc on the first tick so passives and worn equipment are folded in - see the same call
    // in MasterEntitySpawner for the (minor, self-healing) effect this has on starting pools.
    add(id, IsStatusValueDirty)

    add(
      id,
      CarryCapacity(
        current = loaded.inventory.totalWeight,
        max = weightLimitCalculator.computeWeightLimit(
          strength = baseStatusValues.strength,
          vitality = baseStatusValues.vitality,
          level = playerBestia.level
        )
      )
    )

    add(id, Persistent)
    // Sent off before a restart, it carries on.
    val journey = StoredJourney.decode(playerBestia.journey)?.toJourney()
    journey?.let { add(id, it) }
    // Its surroundings live while it does, master online or not, so the wild can find it.
    add(id, SimulationAnchor(if (journey != null) AnchorPriority.TRAVELLER else AnchorPriority.RESTING))
    // What it sees of the routes is its master's knowledge too.
    add(id, Vicinity())
    add(id, OwnedBestia(masterId = playerBestia.master.id, playerBestiaId = playerBestia.id))
    add(id, BestiaTag(playerBestia.name, playerBestia.master.name))
    statusEffectPersistenceService.attach(this, id, loaded.statusEffects)

    attachIdleAi(id, playerBestia)
    // After the AI, whose home it moves to the station.
    stationWorkers.resume(this, id)
  }

  /**
   * Gives an owned bestia the same AI a wild one of its species gets, narrowed by whatever standing order its
   * owner has set.
   *
   * Player bestias had no AI at all before: an owned creature the player was not currently driving simply stood
   * still. It gets one here so that "what my bestia does while I am busy" becomes a thing the player can
   * configure — see [net.bestia.zone.ai.profile.AiConfig]. The think and act stages skip whichever entity is
   * actually being driven, via [net.bestia.zone.ai.ecs.PlayerControlled].
   */
  private fun net.bestia.zone.ecs.core.World.attachIdleAi(
    id: net.bestia.zone.util.EntityId,
    playerBestia: PlayerBestia,
  ) {
    val profileId = playerBestia.bestia.aiProfile ?: return
    val profile = aiProfileRegistry.get(profileId) ?: run {
      LOG.warn {
        "Player bestia ${playerBestia.id} references unknown AI profile '$profileId', spawning without idle AI"
      }
      return
    }

    // Home is where it stands now, not a species spawn point: a bestia told to patrol should patrol where its
    // owner left it.
    val species = playerBestia.bestia
    val orders = SpeciesJobs.fitted(species, playerBestia.aiConfig)
    add(id, aiAgentFactory.create(profile, species.defaultAttack, species.aspd, homePosition = playerBestia.position, config = orders))
  }

  /**
   * Unlike a master, a bestia only has the slots and armor types its species declares (`equip-slots` and
   * `armor-types` in the mob YML). The client knows the same masks from its static bestia DB; this is the
   * server-side half of that rule.
   */
  private fun buildEquipment(playerBestia: PlayerBestia): Equipment {
    val now = Instant.now()

    return Equipment(
      availableSlotMask = playerBestia.bestia.equipSlotMask,
      wearableArmorTypeMask = playerBestia.bestia.armorTypeMask,
      worn = playerBestia.container.equipped().mapValues { (_, slot) ->
        Equipment.EquippedItem(
          itemId = slot.template.id,
          uniqueId = slot.uniqueId,
          upgradeLevel = slot.itemInstance?.upgradeLevel ?: 0,
          durability = slot.durability,
          maxDurability = slot.maxDurability,
          slots = slot.slots,
          itemLevel = itemStats.itemLevelOf(slot),
          rolledStats = slot.rolledStats,
          provenance = slot.heldProvenance,
          essences = slot.essences,
          enchantments = slot.enchantments(now)
        )
      }.toMutableMap(),
      quiver = playerBestia.container.quiver.toMutableList()
    )
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
