package net.bestia.zone.ai.profile

import jakarta.persistence.AttributeConverter
import jakarta.persistence.Converter

/**
 * A carrier's route in one short column: from, to, `G` for the guild storage, the carried items joined by `,`, the
 * kept item, its amount and when to leave, joined by `|`. Empty for no route.
 */
@Converter
class TransportRouteConverter : AttributeConverter<TransportRoute, String?> {

  override fun convertToDatabaseColumn(route: TransportRoute?): String? {
    if (route == null || route == TransportRoute()) return null

    return listOf(
      route.fromPlaceId?.toString().orEmpty(),
      route.toPlaceId?.toString().orEmpty(),
      if (route.toGuildStorage) GUILD_STORAGE else "",
      route.carry.joinToString(ENTRY),
      route.keepItemId?.toString().orEmpty(),
      route.keepAmount.toString(),
      route.leaveWhen.name,
    ).joinToString(FIELD)
  }

  override fun convertToEntityAttribute(column: String?): TransportRoute {
    if (column.isNullOrBlank()) return TransportRoute()

    val fields = column.split(FIELD)
    return TransportRoute(
      fromPlaceId = fields.getOrNull(0)?.toLongOrNull(),
      toPlaceId = fields.getOrNull(1)?.toLongOrNull(),
      toGuildStorage = fields.getOrNull(2) == GUILD_STORAGE,
      carry = fields.getOrNull(3).orEmpty().split(ENTRY).mapNotNull { it.toLongOrNull() },
      keepItemId = fields.getOrNull(4)?.toLongOrNull(),
      keepAmount = fields.getOrNull(5)?.toIntOrNull() ?: 0,
      leaveWhen = TransportRoute.LeaveWhen.entries.find { it.name == fields.getOrNull(6) } ?: TransportRoute.LeaveWhen.FULL_LOAD,
    )
  }

  private companion object {
    const val FIELD = "|"
    const val ENTRY = ","
    const val GUILD_STORAGE = "G"
  }
}
