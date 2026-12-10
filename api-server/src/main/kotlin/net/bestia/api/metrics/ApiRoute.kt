package net.bestia.api.metrics

/**
 * Which part of the API a request was for, as a tag: a closed set, never a raw path and never an id in it. The
 * filter that turns a request away answers before any route template exists, so it classifies the path itself.
 */
enum class ApiRoute {
  MAP_TILE,
  MAP_HABITAT,
  MAP_PLACES,
  MAP_SERVICES,
  MAP_MARKERS,
  MAP_META,
  MAP_FIND,
  MAP_PLACE,
  EMBLEM,
  TEXT,
  MASTERS,
  CATALOG,
  CHAT,
  ORDERS,
  LETTERS,
  PARCELS,
  AUCTION,
  SURVEYS,
  PUSH,
  GM,
  WS,
  OTHER,
  ;

  /** Whether `api.endpoint.*` counts what became of its requests: the routes with something to cache. */
  val cached: Boolean get() = this in CACHED

  companion object {
    private val CACHED = setOf(MAP_TILE, MAP_HABITAT, MAP_PLACES, MAP_SERVICES, MAP_MARKERS, MAP_META, EMBLEM, TEXT)

    private const val PREFIX = "/v1/web-client/"
    private val MAP = Regex("""^/v1/web-client/masters/[^/]+/map/([a-z]+)(/.*)?$""")

    fun of(path: String): ApiRoute {
      if (!path.startsWith(PREFIX)) {
        return OTHER
      }

      MAP.matchEntire(path)?.let { match ->
        return when (match.groupValues[1]) {
          "t" -> MAP_TILE
          "h" -> MAP_HABITAT
          "p" -> MAP_PLACES
          "s" -> MAP_SERVICES
          "m" -> MAP_MARKERS
          "meta" -> MAP_META
          "find" -> MAP_FIND
          "places" -> MAP_PLACE
          else -> OTHER
        }
      }

      val rest = path.removePrefix(PREFIX)
      return when {
        rest.startsWith("emblems/") -> EMBLEM
        rest.startsWith("texts/") -> TEXT
        rest.startsWith("catalog") -> CATALOG
        rest.startsWith("push/") -> PUSH
        rest.startsWith("gm/") -> GM
        rest == "ws" -> WS
        rest.startsWith("masters") -> when {
          rest.endsWith("/chat") || rest.endsWith("/chat/whisper") -> CHAT
          rest.endsWith("/orders") -> ORDERS
          rest.contains("/letters") -> LETTERS
          rest.contains("/parcels") -> PARCELS
          rest.contains("/auction") -> AUCTION
          rest.contains("/theodolites") -> SURVEYS
          else -> MASTERS
        }

        else -> OTHER
      }
    }
  }
}
