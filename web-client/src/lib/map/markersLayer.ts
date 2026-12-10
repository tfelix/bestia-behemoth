import L from "leaflet";
import { call } from "#lib/api/client.ts";
import type { MapMarker, MapMeta } from "#lib/api/model.ts";
import { latLngsOf, MARKER_STYLES, markersToDraw } from "./markerShapes";
import { inWorld } from "./tiles";

/**
 * The war zones, ward fields and borders on the tiles in view, as the master may see them. Call [changed] with the
 * revision of a `MapMarkersChanged` event: every tile is asked again, at least at that revision.
 */
export function markersLayer(
  masterId: number,
  map: L.Map,
  meta: MapMeta,
): { group: L.LayerGroup; changed: (revision: number) => void } {
  const group = L.layerGroup();
  const tiles = new Map<string, MapMarker[]>();
  /** Tiles asked for at the current revision; the others keep showing what they had until their answer comes. */
  const asked = new Set<string>();
  let revision = 0;
  let generation = 0;

  const draw = () => {
    group.clearLayers();
    for (const marker of markersToDraw(tiles.values())) {
      const style = MARKER_STYLES[marker.style] ?? MARKER_STYLES.PROVINCE;
      const options = {
        color: style.color,
        weight: style.weight,
        fill: style.fill > 0,
        fillOpacity: style.fill,
        interactive: false,
      };
      const shape =
        marker.radius != null && marker.east != null && marker.north != null
          ? L.circle([marker.north, marker.east], {
              ...options,
              radius: marker.radius,
            })
          : L.polygon(latLngsOf(marker.points ?? []), options);
      if (marker.label) shape.bindTooltip(marker.label);
      shape.addTo(group);
    }
  };

  const refresh = () => {
    const level = Math.max(Math.round(-map.getZoom()), meta.minLevel);
    const current = generation;
    const span = meta.tileSize * 2 ** level;
    const bounds = map.getBounds();
    for (
      let x = Math.floor(bounds.getWest() / span);
      x <= Math.floor(bounds.getEast() / span);
      x++
    ) {
      for (
        let y = Math.floor(bounds.getSouth() / span);
        y <= Math.floor(bounds.getNorth() / span);
        y++
      ) {
        const id = `${level}/${x}/${y}`;
        if (
          asked.has(id) ||
          !inWorld(
            { level, x, y },
            meta.tileSize,
            meta.worldWidthMetres,
            meta.worldHeightMetres,
          )
        )
          continue;
        asked.add(id);

        call(`/v1/web-client/masters/${masterId}/map/m/${id}?rev=${revision}`)
          .then((r) => (r.ok ? (r.json() as Promise<MapMarker[]>) : []))
          .then((markers) => {
            if (current !== generation) return;
            tiles.set(id, markers);
            draw();
          })
          .catch(() => {
            if (current === generation) asked.delete(id);
          });
      }
    }
  };

  const zoomed = () => {
    generation++;
    tiles.clear();
    asked.clear();
    draw();
    refresh();
  };

  const changed = (latest: number) => {
    revision = Math.max(revision, latest);
    asked.clear();
    refresh();
  };

  map.on("zoomend", zoomed);
  map.on("moveend", refresh);
  map.whenReady(refresh);
  return { group, changed };
}
