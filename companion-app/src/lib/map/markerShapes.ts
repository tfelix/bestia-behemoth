import type { MapMarker } from "#lib/api/model.ts";

export type MarkerStyle = { color: string; fill: number; weight: number };

/**
 * As the game draws them (`map_view.gd`), in drawing order: broad shapes first, so a war zone is never hidden under
 * a province border.
 */
export const MARKER_STYLES: Record<string, MarkerStyle> = {
  PROVINCE: { color: "#594738", fill: 0, weight: 1 },
  SETTLEMENT: { color: "#735233", fill: 0, weight: 1.5 },
  STRONGHOLD_GROUNDS: { color: "#d9a633", fill: 0.08, weight: 2 },
  PROTECTED_ZONE: { color: "#4d94e0", fill: 0.08, weight: 2 },
  WAR_ZONE: { color: "#d1291f", fill: 0.15, weight: 2 },
  TREASURE: { color: "#e6ad33", fill: 0, weight: 2 },
};

const ORDER = Object.keys(MARKER_STYLES);

/** Leaflet's CRS.Simple has latitude = north metres and longitude = east metres. */
export function latLngsOf(points: readonly number[]): [number, number][] {
  const latLngs: [number, number][] = [];
  for (let i = 0; i + 1 < points.length; i += 2)
    latLngs.push([points[i + 1], points[i]]);
  return latLngs;
}

/** By id, since a marker larger than a tile comes with every tile it touches; sorted into drawing order. */
export function markersToDraw(
  tiles: Iterable<readonly MapMarker[]>,
): MapMarker[] {
  const byId = new Map<string, MapMarker>();
  for (const markers of tiles)
    for (const marker of markers) byId.set(marker.id, marker);
  return [...byId.values()].sort(
    (a, b) => ORDER.indexOf(a.style) - ORDER.indexOf(b.style),
  );
}
