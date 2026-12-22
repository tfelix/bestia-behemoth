/**
 * A rectangle on the drawn map, in pixels from the world's corner and not the window's, so that what overlaps what
 * depends on the zoom alone and nothing changes while the map is panned.
 */
export type Box = { left: number; top: number; right: number; bottom: number };

export type Point = { x: number; y: number };

export function boxAround(at: Point, width: number, height = width): Box {
	return { left: at.x - width / 2, top: at.y - height / 2, right: at.x + width / 2, bottom: at.y + height / 2 };
}

export function overlap(a: Box, b: Box): boolean {
	return a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom;
}

/** Where a place in metres is drawn at [zoom]: Leaflet's zoom, 2^zoom pixels per metre, north up. */
export function pixelOf(place: Point, zoom: number): Point {
	const scale = 2 ** zoom;
	return { x: place.x * scale, y: -place.y * scale };
}

/** The room already given away on the drawn map. */
export class Taken {
	/** Boxes by the cells they touch: a town far away is never compared with. */
	private readonly cells = new Map<string, Box[]>();

	claim(box: Box): void {
		for (const key of cellsOf(box)) {
			const there = this.cells.get(key);
			if (there) there.push(box);
			else this.cells.set(key, [box]);
		}
	}

	isFree(box: Box): boolean {
		return cellsOf(box).every((key) => !(this.cells.get(key) ?? []).some((it) => overlap(it, box)));
	}

	/** The middle of the free place for a box closest to [at], or null when there is none within [reach] pixels. */
	freeSpot(at: Point, reach: number, width: number, height = width): Point | null {
		if (this.isFree(boxAround(at, width, height))) return at;
		const step = Math.max(MIN_STEP, reach / 12);
		for (let distance = step; distance <= reach; distance += step) {
			for (const [dx, dy] of DIRECTIONS) {
				const spot = { x: at.x + dx * distance, y: at.y + dy * distance };
				if (this.isFree(boxAround(spot, width, height))) return spot;
			}
		}
		return null;
	}
}

const CELL = 128;

const MIN_STEP = 4;

const DIRECTIONS = Array.from({ length: 16 }, (_, i) => {
	const angle = (i * Math.PI) / 8;
	return [Math.cos(angle), Math.sin(angle)] as const;
});

function cellsOf(box: Box): string[] {
	const keys: string[] = [];
	for (let x = Math.floor(box.left / CELL); x <= Math.floor(box.right / CELL); x++) {
		for (let y = Math.floor(box.top / CELL); y <= Math.floor(box.bottom / CELL); y++) keys.push(`${x}/${y}`);
	}
	return keys;
}
