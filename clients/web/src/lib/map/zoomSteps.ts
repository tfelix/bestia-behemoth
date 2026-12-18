import type L from 'leaflet';
import type { MapMeta } from '#lib/api/model.ts';

/** One step past 1 m per pixel: tiles of level 0, drawn twice their size. */
export const MAX_ZOOM = 1;

/**
 * The Leaflet zooms the map may rest at, lowest first: one for each level the server has tiles for. A level is
 * metres per pixel as a power of two and a Leaflet zoom is the other way round, so level 3 is zoom -3.
 */
export function zoomsOf(meta: Pick<MapMeta, 'levels'>): number[] {
	const zooms = meta.levels.map((level) => 0 - level).sort((a, b) => a - b);
	// The finest tiles may be magnified once, as before: at 1 m per pixel a house is still small on a phone.
	if (meta.levels.includes(0)) zooms.push(MAX_ZOOM);
	return zooms;
}

/**
 * Where the map rests when it is asked for [wanted]: the next step in that direction from [current], whatever
 * the size of the jump asked for. One turn of the wheel is one step, also where two steps are far apart.
 */
export function restAt(zooms: number[], current: number | undefined, wanted: number): number {
	if (zooms.includes(wanted)) return wanted;
	if (current === undefined || !zooms.includes(current)) return nearest(zooms, wanted);
	if (wanted > current) return zooms.find((zoom) => zoom > current) ?? current;
	if (wanted < current) return zooms.findLast((zoom) => zoom < current) ?? current;
	return current;
}

/** The closer of two equally near steps, as in the game: a map a step too close still shows the shops. */
function nearest(zooms: number[], wanted: number): number {
	return zooms.reduce((best, zoom) => (Math.abs(zoom - wanted) <= Math.abs(best - wanted) ? zoom : best));
}

/**
 * Makes [map] rest on [zooms] only. Leaflet has no option for a list of zooms, but every way it changes the
 * zoom (wheel, pinch, buttons, setView) passes through one function, so that is the place to step in.
 */
export function keepToSteps(map: L.Map, zooms: number[]): void {
	const stepped = map as unknown as { _limitZoom(zoom: number): number; _zoom: number | undefined };
	const limit = stepped._limitZoom.bind(map);
	stepped._limitZoom = (zoom) => restAt(zooms, stepped._zoom, limit(zoom));
}
