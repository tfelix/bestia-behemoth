import { describe, expect, it } from 'vitest';
import { inWorld, picturePath, serverTileOf, spanMetres, levelAt, tilesIn } from './tiles';

describe('tile addressing', () => {
	it('maps a Leaflet tile to the server tile at the same place', () => {
		// Leaflet's row -1 is the band just north of the equator, which is the server's row 0.
		expect(serverTileOf({ x: 3, y: -1, z: -4 })).toEqual({ level: 4, x: 3, y: 0 });
		expect(serverTileOf({ x: 0, y: -8, z: 0 })).toEqual({ level: 0, x: 0, y: 7 });
	});

	it('asks for the picture of another world under another path', () => {
		const tile = { level: 3, x: 1, y: 2 };
		expect(picturePath(5, tile, '7-ab')).toBe('/v1/web-client/masters/5/map/t/3/1/2.png?v=7-ab');
		expect(picturePath(5, tile, '8 &x')).toBe('/v1/web-client/masters/5/map/t/3/1/2.png?v=8%20%26x');
	});

	it('spans tileSize times two to the level', () => {
		expect(spanMetres(0, 256)).toBe(256);
		expect(spanMetres(3, 256)).toBe(2048);
	});

	it('asks for nothing outside the world', () => {
		expect(inWorld({ level: 9, x: 0, y: 0 }, 256, 128_000, 128_000)).toBe(true);
		expect(inWorld({ level: 9, x: 1, y: 0 }, 256, 128_000, 128_000)).toBe(false);
		expect(inWorld({ level: 0, x: -1, y: 0 }, 256, 128_000, 128_000)).toBe(false);
	});
});

describe('the tiles of a view', () => {
	const meta = { tileSize: 256, minLevel: 0, maxLevel: 7, worldWidthMetres: 128_000, worldHeightMetres: 128_000 };

	it('covers the view in reading order and leaves out what lies beyond the world', () => {
		const view = { west: -100, south: 1000, east: 1500, north: 1100 };
		expect(tilesIn(view, 2, meta)).toEqual([
			{ level: 2, x: 0, y: 0 },
			{ level: 2, x: 1, y: 0 },
			{ level: 2, x: 0, y: 1 },
			{ level: 2, x: 1, y: 1 }
		]);
	});

	it('shows the finest level magnified past its own zoom', () => {
		expect(levelAt(-3, meta)).toBe(3);
		expect(levelAt(1, meta)).toBe(0);
		expect(levelAt(-9, meta)).toBe(7);
	});
});
