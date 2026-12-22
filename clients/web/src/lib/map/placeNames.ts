import type { Place } from '#lib/api/model.ts';
import { boxAround, pixelOf, type Box, type Point, type Taken } from './boxes';

/** How a name is written, in pixels: its size, and how far its baseline stands above the place, as in the game (`map_view.gd`). */
type NameStyle = { size: number; lift: number };

/** By tier, the most important first. [radius] is that of the symbol in the tiles. */
export const TIERS: Record<string, NameStyle & { radius: number }> = {
	CITY: { size: 18, lift: 20, radius: 15 },
	TOWN: { size: 16, lift: 16, radius: 11 },
	VILLAGE: { size: 13, lift: 13.5, radius: 8.5 },
	HAMLET: { size: 12, lift: 10, radius: 5 }
};

const SITE_STYLE: NameStyle = { size: 12, lift: 11.3 };

/** From this level on a town is a symbol in the tiles; closer in the tiles draw the town itself. */
export const SYMBOLS_FROM_LEVEL = 4;

/** What of a line of text lies above its baseline and below it, in parts of its size. */
export const ASCENT = 0.8;
const DESCENT = 0.2;

/** Pixels kept free left and right of a name. */
const MARGIN = 4;

/** The width of [text] in pixels when it is written [size] pixels high. */
export type Measure = (text: string, size: number) => number;

export type PlaceName = { place: Place; text: string; at: Point } & NameStyle;

/** The room a name takes. */
function boxOf(name: PlaceName, measure: Measure): Box {
	const baseline = name.at.y - name.lift;
	const middle = baseline + ((DESCENT - ASCENT) / 2) * name.size;
	return boxAround({ x: name.at.x, y: middle }, measure(name.text, name.size) + 2 * MARGIN, name.size * (ASCENT + DESCENT));
}

/**
 * The settlements' names that fit, a city's before a town's and so on. A name may cover the symbol of a smaller
 * place, never that of an equal or larger one.
 */
export function nameSettlements(settlements: Place[], zoom: number, taken: Taken, measure: Measure): PlaceName[] {
	const names: PlaceName[] = [];
	for (const [tier, style] of Object.entries(TIERS)) {
		const places = settlements.filter((it) => it.tier === tier).sort((a, b) => (a.id < b.id ? -1 : 1));
		if (0 - zoom >= SYMBOLS_FROM_LEVEL) {
			for (const place of places) taken.claim(boxAround(pixelOf(place, zoom), 2 * style.radius));
		}
		names.push(...namesThatFit(places, style, zoom, taken, measure));
	}
	return names;
}

/** The names of [sites] that fit, in the order given. */
export function nameSites(sites: Place[], zoom: number, taken: Taken, measure: Measure): PlaceName[] {
	return namesThatFit(sites, SITE_STYLE, zoom, taken, measure);
}

function namesThatFit(places: Place[], style: NameStyle, zoom: number, taken: Taken, measure: Measure): PlaceName[] {
	const names: PlaceName[] = [];
	for (const place of places) {
		if (!place.name) continue;
		const name = { place, text: place.name, at: pixelOf(place, zoom), size: style.size, lift: style.lift };
		const box = boxOf(name, measure);
		if (!taken.isFree(box)) continue;
		taken.claim(box);
		names.push(name);
	}
	return names;
}
