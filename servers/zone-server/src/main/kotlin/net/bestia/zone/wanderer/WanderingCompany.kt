package net.bestia.zone.wanderer

/**
 * One or more characters who travel together. The agenda is walked through in order and then over again.
 *
 * @property pace tiles per real second on the road; slower than a body walks, so a body can always catch up
 */
data class WanderingCompany(
  val id: String,
  val members: List<String>,
  val pace: Double,
  val agenda: List<AgendaStop>,
) {

  /** What the company is called, as a translation key. */
  val nameKey: String
    get() {
      return WandererKeys.companyName(id)
    }
}
