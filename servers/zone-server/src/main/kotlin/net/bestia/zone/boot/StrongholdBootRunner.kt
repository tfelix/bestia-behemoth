package net.bestia.zone.boot

import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.stronghold.StrongholdCells
import net.bestia.zone.ecs.core.World
import net.bestia.zone.stronghold.EmpyriteSeedDiscoveries
import net.bestia.zone.stronghold.EmpyriteSeedRegistry
import net.bestia.zone.stronghold.EmpyriteSeedWaking
import net.bestia.zone.stronghold.EmpyriteSites
import net.bestia.zone.stronghold.GuildStorages
import net.bestia.zone.stronghold.Empyrites
import net.bestia.zone.stronghold.Stewards
import net.bestia.zone.stronghold.StrongholdRegistry
import net.bestia.zone.stronghold.Watchers
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * Restores the awake Empyrite Seeds and who discovered them, and wakes more if guilds were approved. After the towns
 * (`@Order(113)`), which skip a seed.
 */
@Component
@Order(114)
class StrongholdBootRunner(
  private val seeds: EmpyriteSeedRegistry,
  private val waking: EmpyriteSeedWaking,
  private val discoveries: EmpyriteSeedDiscoveries,
  private val strongholds: StrongholdRegistry,
  private val sites: EmpyriteSites,
  private val cells: StrongholdCells,
  private val ownedCells: OwnedCells,
  private val guildStorages: GuildStorages,
  private val world: World,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    seeds.restoreAll()
    waking.wakeAtBoot()
    discoveries.restoreAll()
    strongholds.restoreAll()
    sites.restoreOwners(world)
    cells.read(ownedCells.current()).into(world)
    guildStorages.loadAll()
  }
}
