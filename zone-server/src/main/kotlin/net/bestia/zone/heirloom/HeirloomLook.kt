package net.bestia.zone.heirloom

/** What a fallen soldier carried. A family that claims an old house lost its signet. */
enum class HeirloomLook(val identifier: String, val noun: String) {
  LOCKET("heirloom_locket", "locket"),
  SIGNET_RING("heirloom_signet_ring", "signet ring"),
  BLADE("heirloom_blade", "blade"),
  HELM("heirloom_helm", "helm");

  companion object {
    private val COMMON = listOf(LOCKET, BLADE, HELM)

    fun of(heirloom: Heirloom): HeirloomLook = of(heirloom.house, heirloom.ancestorSeed)

    fun of(house: Int?, ancestorSeed: Long): HeirloomLook {
      if (house != null) return SIGNET_RING

      return COMMON[Math.floorMod(ancestorSeed, COMMON.size.toLong()).toInt()]
    }
  }
}
