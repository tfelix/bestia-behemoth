import { describe, expect, it } from 'vitest';
import type { Place, Region, Service } from '#lib/api/model.ts';
import { layOut, spotKey, type Known } from './layout';

const measure = (text: string, size: number) => text.length * size * 0.7;

const town = (id: string, tier: string, x: number, y = 0): Place => ({ id, kind: 'SETTLEMENT', x, y, name: id, tier });
const site = (id: string, kind: string, x: number, y = 0, name?: string): Place => ({ id, kind, x, y, name });
const service = (id: string, kind: string, x: number, y = 0): Service => ({ id, kind, x, y, settlement: 'Hartford' });
const region = (id: number, name: string, x: number, spanMetres: number, water = false): Region => ({ id, name, x, y: 0, water, spanMetres });

const drawn = (known: Partial<Known>, level: number, hidden: string[] = []) =>
	layOut({ places: [], services: [], regions: [], ...known }, 0 - level, hidden, measure);
const named = (layout: ReturnType<typeof drawn>) => layout.names.map((it) => it.text);

describe('names', () => {
	it('keeps the larger place where two names collide, whatever order they came in', () => {
		const places = [town('Hamlet', 'HAMLET', 0), town('Village', 'VILLAGE', 40), town('City', 'CITY', 80)];
		expect(named(drawn({ places }, 4))).toEqual(['City']);
		expect(named(drawn({ places: [...places].reverse() }, 4))).toEqual(['City']);
	});

	it('names both once the zoom gives them room', () => {
		const places = [town('Village', 'VILLAGE', 0), town('City', 'CITY', 400)];
		expect(named(drawn({ places }, 5))).toEqual(['City']);
		expect(named(drawn({ places }, 1))).toEqual(['City', 'Village']);
	});

	it('keeps a name off the symbol of an equal town, but not a city off a hamlet', () => {
		// The name of the place at 0 lies where the other one's symbol is, 16 m to a pixel.
		expect(named(drawn({ places: [town('A', 'TOWN', 0), town('B', 'TOWN', 0, 320)] }, 4))).toEqual(['B']);
		expect(named(drawn({ places: [town('A', 'CITY', 0), town('b', 'HAMLET', 0, 400)] }, 4))).toContain('A');
	});

	it('names sites close in only', () => {
		const places = [site('1', 'FORT', 0, 0, 'Harrow Keep')];
		expect(named(drawn({ places }, 3))).toEqual(['Harrow Keep']);
		expect(named(drawn({ places }, 4))).toEqual([]);
		expect(drawn({ places }, 4).sites).toHaveLength(1);
	});
});

describe('sites', () => {
	const drawnSites = (places: Place[], level: number, hidden: string[] = []) => drawn({ places }, level, hidden).sites.map((it) => it.place.id);

	it('leaves out a site on a town symbol, which only the far levels have', () => {
		const places = [town('Hartford', 'TOWN', 0), site('tomb', 'TOMB', 100)];
		expect(drawnSites(places, 4)).toEqual([]);
		expect(drawnSites(places, 2)).toEqual(['tomb']);
	});

	it('keeps the more important of two that collide, on its own spot', () => {
		const places = [site('tomb', 'TOMB', 0), site('fort', 'FORT', 40)];
		const { sites } = drawn({ places }, 3);
		expect(sites.map((it) => [it.place.id, it.at.x])).toEqual([['fort', 5]]);
	});

	it('hides a whole group by its key', () => {
		const places = [site('tomb', 'TOMB', 0), site('fort', 'FORT', 4000), site('vent', 'VOLCANIC_VENT', 8000)];
		expect(drawnSites(places, 3, ['SITES_REMAINS', 'MERCHANT'])).toEqual(['fort', 'vent']);
	});

	it('still draws a kind this build does not know', () => {
		expect(drawnSites([site('new', 'OBSERVATORY', 0)], 3)).toEqual(['new']);
	});
});

describe('services', () => {
	const groups = (services: Service[], level: number, hidden: string[] = []) => drawn({ services }, level, hidden).services;
	const summary = (services: Service[], level: number) => groups(services, level).map((it) => `${it.kind} ${it.members.length}`);

	it('groups one kind where its icons would cover each other and splits it closer in', () => {
		const shops = [service('1', 'MERCHANT', 0), service('2', 'MERCHANT', 30), service('3', 'MERCHANT', 60), service('4', 'MERCHANT', 500)];
		expect(summary(shops, 2)).toEqual(['MERCHANT 1', 'MERCHANT 3']);
		expect(summary(shops, 0)).toEqual(['MERCHANT 1', 'MERCHANT 1', 'MERCHANT 1', 'MERCHANT 1']);
	});

	it('groups the same way whichever tile came first', () => {
		const shops = Array.from({ length: 30 }, (_, i) => service(String(100 + i), 'MERCHANT', (i * 37) % 200, (i * 53) % 200));
		const once = groups(shops, 2);
		expect(groups([...shops].reverse(), 2)).toEqual(once);
	});

	it('leaves no icon on another', () => {
		const kinds = ['MERCHANT', 'INN', 'TEMPLE', 'GUARD', 'MARKET', 'BESTIA_CENTER'];
		const crowd = Array.from({ length: 48 }, (_, i) => service(String(100 + i), kinds[i % 6], (i * 37) % 300, (i * 53) % 300));
		const icons = groups(crowd, 2);
		expect(icons.reduce((sum, it) => sum + it.members.length, 0)).toBe(48);
		for (const a of icons) {
			for (const b of icons) if (a !== b) expect(Math.max(Math.abs(a.at.x - b.at.x), Math.abs(a.at.y - b.at.y))).toBeGreaterThanOrEqual(24);
		}
	});

	it('never groups or moves a landmark', () => {
		const seeds = [service('1', 'EMPYRITE_SEED', 0), service('2', 'EMPYRITE_SEED', 8), service('3', 'INN', 4)];
		const icons = groups(seeds, 2);
		expect(icons.filter((it) => it.kind === 'EMPYRITE_SEED').map((it) => it.at.x)).toEqual([0, 2]);
	});

	it('leaves out the kinds switched off', () => {
		expect(groups([service('1', 'INN', 0), service('2', 'MARKET', 900)], 2, ['INN']).map((it) => it.kind)).toEqual(['MARKET']);
	});
});

describe('the key of a spot', () => {
	const keysOf = (known: Partial<Known>) => {
		const { names, services } = drawn(known, 2);
		return [...names.map((it) => spotKey('name', it.place)), ...services.map((it) => spotKey('service', it.members))];
	};

	it('changes with the kind of a service or the name of a town, whose ids stay', () => {
		expect(keysOf({ services: [service('1', 'EMPYRITE_SEED', 0)] })).not.toEqual(keysOf({ services: [service('1', 'STRONGHOLD', 0)] }));
		const hartford = town('1', 'TOWN', 0);
		expect(keysOf({ places: [hartford] })).not.toEqual(keysOf({ places: [{ ...hartford, name: 'Oakrest' }] }));
	});

	it('stays when the same answer comes again', () => {
		const known = { places: [town('1', 'TOWN', 0)], services: [service('2', 'INN', 900), service('3', 'INN', 910)] };
		expect(keysOf(structuredClone(known))).toEqual(keysOf(known));
	});
});

describe('regions', () => {
	const regions = (known: Partial<Known>, level: number) => drawn(known, level).regions;

	it('names the country from level 4 on, and none that is too narrow', () => {
		const fells = [region(1, 'Harrow Fells', 0, 8000)];
		expect(regions({ regions: fells }, 3)).toEqual([]);
		expect(regions({ regions: fells }, 4).map((it) => it.lines.join(' '))).toEqual(['HARROW FELLS']);
		expect(regions({ regions: [region(1, 'Harrow Fells', 0, 99 * 128)] }, 7)).toEqual([]);
	});

	it('writes a wide region larger and wider apart', () => {
		const [narrow] = regions({ regions: [region(1, 'Sarysteppe Waste', 0, 9000)] }, 6);
		const [wide] = regions({ regions: [region(1, 'Sarysteppe Waste', 0, 30_000)] }, 6);
		expect(wide.size).toBeGreaterThan(narrow.size);
		expect(wide.tracking).toBeGreaterThan(narrow.tracking);
	});

	it('breaks a long name rather than running out of its region', () => {
		const [name] = regions({ regions: [region(1, 'the wood of Silberdelvers', 0, 11_000)] }, 6);
		expect(name.lines).toEqual(['THE WOOD OF', 'SILBERDELVERS']);
	});

	it('keeps clear of a town, and gives way when there is no room beside it', () => {
		const places = [town('Hartford', 'CITY', 0)];
		const [name] = regions({ places, regions: [region(1, 'Harrow Fells', 0, 16_000)] }, 5);
		expect(name.at).not.toEqual({ x: 0, y: -0 });

		const crowd = Array.from({ length: 81 }, (_, i) => town(`T${i}`, 'TOWN', ((i % 9) - 4) * 900, (Math.floor(i / 9) - 4) * 900));
		expect(regions({ places: crowd, regions: [region(1, 'Harrow Fells', 0, 7000)] }, 6)).toEqual([]);
	});
});
