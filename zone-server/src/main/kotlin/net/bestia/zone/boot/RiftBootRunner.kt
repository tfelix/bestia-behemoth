package net.bestia.zone.boot

import net.bestia.zone.worldevent.rift.Rifts
import net.bestia.zone.worldevent.rift.SealStones
import net.bestia.zone.worldevent.ward.Wards
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/** Loads the rifts still forming or open, the seal stones of those sealed and the ward pillars. In the "world" group. */
@Component
@Order(6)
class RiftBootRunner(
  private val rifts: Rifts,
  private val sealStones: SealStones,
  private val wards: Wards,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    rifts.loadAll()
    sealStones.loadAll()
    wards.loadAll()
  }
}
