import type { Region } from '#lib/api/model.ts';
import { boxAround, pixelOf, type Point, type Taken } from './boxes';
import type { Measure } from './placeNames';

/** The country is named from this level on; closer in a name would lie across the whole window. */
export const REGIONS_FROM_LEVEL = 4;

/** A region narrower than this on the map keeps its name to itself. */
const MIN_SPAN = 130;

const MIN_SIZE = 10;
const MAX_SIZE = 19;
export const LINE_HEIGHT = 1.25;

/** Space between two letters, in parts of their size: at least, and at most where a wide region leaves room. */
const MIN_TRACKING = 0.18;
const MAX_TRACKING = 0.7;

/** How much of a region's width its name fills, and how far it may run over it when it is long. */
const FILL = 0.7;
const OVERRUN = 1.1;

/** Pixels kept free around a name: soft letters close together read as one long name. */
const MARGIN = 8;

/** How far a name may move to keep clear of the towns, in parts of its region's width. */
const REACH = 0.25;

/** [size] and [tracking] in pixels. */
export type RegionName = { region: Region; lines: string[]; size: number; tracking: number; at: Point };

/** The names of the regions wide enough at [zoom] and with room between what is [taken], the largest region first. */
export function nameRegions(regions: Region[], zoom: number, taken: Taken, measure: Measure): RegionName[] {
	const names: RegionName[] = [];
	for (const region of [...regions].sort((a, b) => b.spanMetres - a.spanMetres || a.id - b.id)) {
		const span = region.spanMetres * 2 ** zoom;
		if (span < MIN_SPAN) continue;

		const { lines, size, tracking, width } = lettering(region.name.toUpperCase(), span, measure);
		if (width > span * OVERRUN) continue;

		const room = [width + 2 * MARGIN, lines.length * size * LINE_HEIGHT + 2 * MARGIN] as const;
		const at = taken.freeSpot(pixelOf(region, zoom), span * REACH, ...room);
		if (at === null) continue;

		taken.claim(boxAround(at, ...room));
		names.push({ region, lines, size, tracking, at });
	}
	return names;
}

/** The largest lettering of [text] that fills [span]: on one line, or on more where the words are long for it. */
function lettering(text: string, span: number, measure: Measure) {
	const words = text.split(' ');
	const choices = Array.from({ length: words.length }, (_, i) => i + 1).map((count) => {
		const lines = broken(words, count);
		const longest = lines.reduce((a, b) => (measure(a, 1) >= measure(b, 1) ? a : b));
		const natural = measure(longest, 1);
		const size = Math.min(MAX_SIZE, Math.max(MIN_SIZE, (span * FILL) / (natural + longest.length * MIN_TRACKING)));
		const room = (span * FILL - natural * size) / longest.length;
		const tracking = Math.min(MAX_TRACKING * size, Math.max(MIN_TRACKING * size, room));
		return { lines, size, tracking, width: natural * size + longest.length * tracking };
	});
	return choices.reduce((best, next) => (next.size > best.size || (best.width > span && next.width < best.width) ? next : best));
}

/** [words] on [count] lines, broken where the longest line comes out shortest. */
function broken(words: string[], count: number): string[] {
	if (count === 1) return [words.join(' ')];
	const choices: string[][] = [];
	for (let first = 1; first <= words.length - count + 1; first++) {
		choices.push([words.slice(0, first).join(' '), ...broken(words.slice(first), count - 1)]);
	}
	return choices.reduce((best, next) => (longestOf(next) < longestOf(best) ? next : best));
}

function longestOf(lines: string[]): number {
	return Math.max(...lines.map((line) => line.length));
}
