package net.bestia.zone.teleport.disturbance

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.mana.ManaTier
import net.bestia.zone.world.mana.ManaTiers
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.rift.Rifts
import org.springframework.stereotype.Service
import kotlin.math.hypot

/**
 * What the world sets against a spell that reaches a far place, in place of a defender's Potency: the docs' "Spell
 * Potency", section "Against the World". Scry and Warp Portal read it; see [FarLanding].
 *
 * ```
 * D = 10 + 5 per km + the mana at the worse end + 60 with an open rift near either end
 * ```
 */
@Service
class Disturbance(
  private val manaTiers: ManaTiers,
  private val rifts: Rifts,
  private val chunkService: ChunkService,
) {

  fun between(from: Vec3L, to: Vec3L): Int {
    val voxel = chunkService.config.voxelSize
    val km = hypot((to.x - from.x).toDouble(), (to.y - from.y).toDouble()) * voxel / 1000.0
    val mana = maxOf(manaOf(manaTiers.tierAt(from)), manaOf(manaTiers.tierAt(to)))
    val rift = if (isRiftNear(from, voxel) || isRiftNear(to, voxel)) OPEN_RIFT else 0

    return (BASE + PER_KM * km).toInt() + mana + rift
  }

  private fun isRiftNear(at: Vec3L, voxel: Double): Boolean {
    val x = at.x * voxel
    val y = at.y * voxel

    return rifts.active().any { it.phase == StoredRift.Phase.OPEN && hypot(it.x - x, it.y - y) <= RIFT_REACH_METRES }
  }

  companion object {
    private const val BASE = 10
    private const val PER_KM = 5
    private const val OPEN_RIFT = 60
    private const val RIFT_REACH_METRES = 1000.0

    /** The mana's share; a storm is the docs' `+40`. */
    fun manaOf(tier: ManaTier): Int = when (tier) {
      ManaTier.CALM -> 0
      ManaTier.STIRRING -> 5
      ManaTier.UNEASY -> 10
      ManaTier.OMINOUS -> 20
      ManaTier.STORMS -> 40
      ManaTier.EVENT -> 50
      ManaTier.SICKNESS, ManaTier.BURN -> 60
    }
  }
}
