package net.bestia.zone.workexp

/**
 * What kind of work an effort payout is for, which decides its pace and who is paid.
 *
 * @param paysWorker whether the worker itself is paid. Otherwise its master is: a bestia at a station or a site works
 *   for its master, while a bestia that gathers learns from it and levels itself, as it does from a kill.
 */
enum class WorkKind(val paysWorker: Boolean) {
  CRAFT(paysWorker = false),
  CONSTRUCTION(paysWorker = false),
  SURVEY(paysWorker = false),
  GATHERING(paysWorker = true),
}
