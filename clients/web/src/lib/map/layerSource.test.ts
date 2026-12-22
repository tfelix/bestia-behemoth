import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { LayerTile, Place } from '#lib/api/model.ts';
import { LayerSource } from './layerSource';

const place = (id: string, x: number, y = 10): Place => ({ id, kind: 'SETTLEMENT', x, y, name: id, tier: 'TOWN' });
const tile = (x: number, y: number, places: Place[] = []): LayerTile => ({ x, y, charted: true, shared: true, places, services: [], markers: [] });
const json = (body: unknown, etag = '"1"') => new Response(JSON.stringify(body), { status: 200, headers: { ETag: etag } });

/** Lets every answer that is ready through. */
const settle = () => vi.advanceTimersByTimeAsync(0);

describe('LayerSource', () => {
	let asked: { path: string; init: RequestInit }[];
	let answer: (path: string) => Response | Promise<Response>;
	let source: LayerSource;
	let changes: number;

	beforeEach(() => {
		vi.useFakeTimers();
		asked = [];
		changes = 0;
		answer = () => json({ tiles: [] });
		source = new LayerSource('/map', { tileSize: 256 }, async (path, init) => {
			asked.push({ path, init });
			return answer(path);
		});
		source.onChange(() => changes++);
	});

	afterEach(() => {
		source.close();
		vi.useRealTimers();
	});

	const view = (level: number, ...xs: number[]) => xs.map((x) => ({ level, x, y: 0 }));

	it('asks once for the tiles in view and not again when the map comes back to them', async () => {
		answer = (path) => json({ tiles: path.includes('/2?') ? [tile(0, 0, [place('Hartford', 5)]), tile(1, 0)] : [tile(0, 0)] });
		source.look(view(2, 0, 1));
		source.look(view(2, 0, 1));
		await settle();
		expect(asked.map((it) => it.path)).toEqual(['/map/layers/2?tiles=0.0,1.0']);
		expect(source.places().map((it) => it.id)).toEqual(['Hartford']);
		expect(changes).toBe(1);

		source.look(view(3, 0));
		await settle();
		source.look(view(2, 0, 1));
		await settle();
		expect(asked).toHaveLength(2);
	});

	it('asks a busy or absent server again, and shows nothing as empty meanwhile', async () => {
		const answers = [() => new Response(null, { status: 503 }), () => Promise.reject(new TypeError('offline')), () => json({ tiles: [tile(0, 0, [place('Hartford', 5)])] })];
		answer = () => answers.shift()!();
		source.look(view(2, 0));
		await settle();
		expect(changes).toBe(0);

		await vi.advanceTimersByTimeAsync(10_000);
		expect(asked).toHaveLength(3);
		expect(source.places()).toHaveLength(1);
	});

	it('asks for a tile again at the next look when the server failed for good', async () => {
		answer = () => new Response(null, { status: 500 });
		source.look(view(2, 0));
		await settle();
		source.look(view(2, 0));
		await settle();
		expect(asked).toHaveLength(2);
		expect(changes).toBe(0);
	});

	it('gives up on tiles that left the view', async () => {
		answer = () => new Promise(() => {});
		source.look(view(2, 0));
		await settle();
		source.look(view(2, 5));
		await settle();
		expect(asked[0].init.signal!.aborted).toBe(true);
		expect(asked[1].init.signal!.aborted).toBe(false);
	});

	it('asks with the ETag and the revision after the markers changed, and tells nobody when nothing is new', async () => {
		answer = () => json({ tiles: [tile(0, 0)] }, '"seven"');
		source.look(view(2, 0));
		await settle();

		answer = () => new Response(null, { status: 304 });
		source.markersChanged(12);
		await settle();
		expect(asked[1].path).toBe('/map/layers/2?tiles=0.0&rev=12');
		expect(new Headers(asked[1].init.headers).get('If-None-Match')).toBe('"seven"');
		expect(changes).toBe(1);
	});

	it('shows the names it knows from the level before until the new level is there', async () => {
		// Level 2 tiles are 1024 m wide, level 1 tiles 512 m.
		answer = () => json({ tiles: [tile(0, 0, [place('West', 100), place('East', 900)])] });
		source.look(view(2, 0));
		await settle();

		let arrive: (response: Response) => void = () => {};
		answer = () => new Promise((resolve) => (arrive = resolve));
		source.look(view(1, 0));
		expect(source.places().map((it) => it.id)).toEqual(['West']);

		arrive(json({ tiles: [tile(0, 0, [place('West', 100), place('Hamlet', 200)])] }));
		await settle();
		expect(source.places().map((it) => it.id)).toEqual(['West', 'Hamlet']);
	});

	it('tells of a change of level even when every tile of it is known', async () => {
		answer = (path) => json({ tiles: [tile(0, 0, [place(path.includes('/2?') ? 'Near' : 'Far', 5)])] });
		source.look(view(2, 0));
		await settle();
		source.look(view(3, 0));
		await settle();

		const before = changes;
		source.look(view(2, 0));
		expect(changes).toBe(before + 1);
		expect(source.places().map((it) => it.id)).toEqual(['Near']);
		source.look(view(2, 0));
		await settle();
		expect(changes).toBe(before + 1);
		expect(asked).toHaveLength(2);
	});

	it('asks again for what never came and what has grown old while the view stays', async () => {
		answer = () => new Response(null, { status: 500 });
		source.look(view(2, 0));
		source.lookAtRegions();
		await settle();
		expect(asked).toHaveLength(2);

		answer = (path) => json(path === '/map/regions' ? { regions: [] } : { tiles: [tile(0, 0, [place('Hartford', 5)])] });
		source.refresh();
		await settle();
		expect(asked).toHaveLength(4);
		expect(source.places()).toHaveLength(1);

		source.refresh();
		await settle();
		expect(asked).toHaveLength(4);

		await vi.advanceTimersByTimeAsync(60_000);
		source.refresh();
		await settle();
		expect(asked.slice(4).map((it) => it.path)).toEqual(['/map/layers/2?tiles=0.0']);
	});

	it('asks for the regions once, and again with their ETag after the charts changed', async () => {
		answer = (path) => json(path === '/map/regions' ? { regions: [{ id: 1, name: 'Harrow Fells', x: 0, y: 0, water: false, spanMetres: 9000 }] } : { tiles: [] });
		source.lookAtRegions();
		source.lookAtRegions();
		await settle();
		source.lookAtRegions();
		expect(asked).toHaveLength(1);
		expect(source.regionNames()).toHaveLength(1);

		answer = () => new Response(null, { status: 304 });
		source.chartsChanged();
		await settle();
		expect(asked).toHaveLength(2);
		expect(new Headers(asked[1].init.headers).get('If-None-Match')).toBe('"1"');
		expect(source.regionNames()).toHaveLength(1);
	});
});
