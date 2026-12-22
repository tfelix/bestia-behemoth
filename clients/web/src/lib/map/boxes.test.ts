import { describe, expect, it } from 'vitest';
import { boxAround, overlap, pixelOf, Taken } from './boxes';

describe('Taken', () => {
	it('is free only where nothing was claimed, also across the cells it is kept in', () => {
		const taken = new Taken();
		taken.claim(boxAround({ x: 128, y: 128 }, 40, 10));

		expect(taken.isFree(boxAround({ x: 112, y: 128 }, 10))).toBe(false);
		expect(taken.isFree(boxAround({ x: 144, y: 128 }, 10))).toBe(false);
		expect(taken.isFree(boxAround({ x: 128, y: 140 }, 10))).toBe(true);
	});

	it('lets boxes touch', () => {
		expect(overlap(boxAround({ x: 0, y: 0 }, 10), boxAround({ x: 10, y: 0 }, 10))).toBe(false);
	});

	it('finds the spot itself, then the nearest free one, then none', () => {
		const taken = new Taken();
		const at = { x: 0, y: 0 };
		expect(taken.freeSpot(at, 60, 24)).toEqual(at);

		taken.claim(boxAround(at, 24));
		const spot = taken.freeSpot(at, 60, 24)!;
		expect(taken.isFree(boxAround(spot, 24))).toBe(true);
		expect(Math.hypot(spot.x, spot.y)).toBeLessThan(36);

		expect(taken.freeSpot(at, 12, 24)).toBeNull();
	});
});

describe('pixelOf', () => {
	it('counts from the corner of the world with north up, so it depends on the zoom alone', () => {
		expect(pixelOf({ x: 800, y: 400 }, -2)).toEqual({ x: 200, y: -100 });
		expect(pixelOf({ x: 800, y: 400 }, 1)).toEqual({ x: 1600, y: -800 });
	});
});
