import { describe, expect, it } from 'vitest';
import { MAX_ZOOM, restAt, zoomsOf } from './zoomSteps';

describe('zoomsOf', () => {
	it('turns levels into zooms, lowest first', () => {
		expect(zoomsOf({ levels: [3, 6] })).toEqual([-6, -3]);
	});

	it('lets the finest tiles be magnified once', () => {
		expect(zoomsOf({ levels: [0, 3, 6] })).toEqual([-6, -3, 0, MAX_ZOOM]);
	});
});

describe('restAt', () => {
	const zooms = [-6, -3, 0];

	it('moves one step for a small move in', () => {
		expect(restAt(zooms, -6, -5)).toBe(-3);
	});

	it('moves one step for a small move out', () => {
		expect(restAt(zooms, 0, -1)).toBe(-3);
	});

	it('stays at the end of the steps', () => {
		expect(restAt(zooms, 0, 1)).toBe(0);
		expect(restAt(zooms, -6, -7)).toBe(-6);
	});

	it('goes straight to a step that is asked for', () => {
		expect(restAt(zooms, -6, 0)).toBe(0);
	});

	it('takes the nearest step for a first view', () => {
		expect(restAt(zooms, undefined, -4)).toBe(-3);
	});

	it('takes the closer of two equally near steps', () => {
		expect(restAt([-6, -4, -2, 0], undefined, -3)).toBe(-2);
	});
});
