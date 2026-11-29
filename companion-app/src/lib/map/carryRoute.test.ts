import { describe, expect, it } from 'vitest';
import type { Bestia, BestiaPlace } from '#lib/api/model.ts';
import { carryRouteOf, headingOf } from './carryRoute';

function chest(id: number, eastMetres: number, northMetres: number): BestiaPlace {
	return { id, name: `Chest ${id}`, kind: 'CHEST', eastMetres, northMetres, radius: 0 };
}

const mine = chest(1, 0, 0);
const workshop = chest(2, 100, 0);
const chests = [mine, workshop];

function carrier(changes: Partial<Bestia>, route: Partial<Bestia['route']> = {}): Bestia {
	return {
		id: 7,
		speciesId: 1,
		species: 'wolf',
		level: 3,
		job: 'TRANSPORT',
		courage: 'STEADY',
		inWorld: true,
		position: { eastMetres: 0, northMetres: 0 },
		asOf: 0,
		metresPerSecond: 4,
		overrides: {},
		rules: [],
		ownOverrides: {},
		allowedJobs: [],
		careItems: { neverUse: [], alsoUse: [] },
		gatherFilter: { skip: [], onlyItems: [] },
		staysOutOfFights: false,
		route: { fromPlaceId: 1, toPlaceId: 2, toGuildStorage: false, carry: [], keepAmount: 0, leaveWhen: 'FULL_LOAD', ...route },
		...changes
	};
}

describe('carry route', () => {
	it('joins the two chests of a carrier, also one that carries only when idle', () => {
		expect(carryRouteOf(carrier({}), chests)).toEqual({ from: mine, to: workshop });
		expect(carryRouteOf(carrier({ job: 'GATHER', fallbackJob: 'TRANSPORT' }), chests)).toEqual({ from: mine, to: workshop });
	});

	it('draws nothing for a bestia that does not carry, or whose chest is gone', () => {
		expect(carryRouteOf(carrier({ job: 'GATHER' }), chests)).toBeNull();
		expect(carryRouteOf(carrier({}, { toPlaceId: 9 }), chests)).toBeNull();
		expect(carryRouteOf(carrier({}, { fromPlaceId: undefined }), chests)).toBeNull();
	});

	it('keeps only the start of a route to the guild storage', () => {
		expect(carryRouteOf(carrier({}, { toPlaceId: undefined, toGuildStorage: true }), chests)).toEqual({ from: mine, to: null });
	});

	it('points east at 0 degrees and north at -90, as the map shows north up', () => {
		expect(headingOf(mine, workshop)).toBe(0);
		expect(headingOf(mine, chest(3, 0, 50))).toBe(-90);
	});
});
