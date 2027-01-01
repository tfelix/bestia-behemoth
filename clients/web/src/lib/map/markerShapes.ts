import type { MapMarker } from '#lib/api/model.ts';

/** [name] is what a marker of the style is called when it brings no label of its own. */
export type MarkerStyle = { color: string; fill: number; weight: number; name: string };

/**
 * As the game draws them (`map_view.gd`), in drawing order: broad shapes first, so a war zone is never hidden under
 * a province border.
 */
export const MARKER_STYLES: Record<string, MarkerStyle> = {
	PROVINCE: { color: '#594738', fill: 0, weight: 2, name: 'Province border' },
	SETTLEMENT: { color: '#735233', fill: 0, weight: 1.5, name: 'Town border' },
	STRONGHOLD_GROUNDS: { color: '#d9a633', fill: 0.08, weight: 2, name: 'Stronghold grounds' },
	PROTECTED_ZONE: { color: '#4d94e0', fill: 0.08, weight: 2, name: 'Protected by a ward stone' },
	WAR_ZONE: { color: '#d1291f', fill: 0.15, weight: 2, name: 'War zone' },
	TREASURE: { color: '#e6ad33', fill: 0, weight: 2, name: 'Something is hidden here' }
};

const ORDER = Object.keys(MARKER_STYLES);

/** What a marker is called. A province has its capital's name, so it says which of the two it is. */
export function markerName(marker: MapMarker): string {
	if (!marker.label) return (MARKER_STYLES[marker.style] ?? MARKER_STYLES.PROVINCE).name;
	return marker.style === 'PROVINCE' ? `Province of ${marker.label}` : marker.label;
}

/** Leaflet's CRS.Simple has latitude = north metres and longitude = east metres. */
export function latLngsOf(points: readonly number[]): [number, number][] {
	const latLngs: [number, number][] = [];
	for (let i = 0; i + 1 < points.length; i += 2) latLngs.push([points[i + 1], points[i]]);
	return latLngs;
}

/** By id, since a marker larger than a tile comes with every tile it touches; sorted into drawing order. */
export function markersToDraw(tiles: Iterable<readonly MapMarker[]>): MapMarker[] {
	const byId = new Map<string, MapMarker>();
	for (const markers of tiles) for (const marker of markers) byId.set(marker.id, marker);
	return [...byId.values()].sort((a, b) => ORDER.indexOf(a.style) - ORDER.indexOf(b.style));
}
