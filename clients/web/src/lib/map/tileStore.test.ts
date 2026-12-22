import { describe, expect, it } from 'vitest';
import type { LayerTile } from '#lib/api/model.ts';
import type { ServerTile } from './tiles';
import { MAX_TILES, TileStore, type Batch } from './tileStore';

const at = (x: number, y = 0, level = 2): ServerTile => ({ level, x, y });
const answered = (batch: Batch): LayerTile[] =>
	batch.tiles.map(({ x, y }) => ({ x, y, charted: true, shared: true, places: [], services: [], markers: [] }));

describe('what the map asks for', () => {
	it('puts the tiles in one request, and never more than the server takes', () => {
		const store = new TileStore();
		expect(store.due([at(3), at(4)])).toEqual([{ tiles: [at(3), at(4)], list: '3.0,4.0', etag: null }]);

		const view = Array.from({ length: MAX_TILES + 6 }, (_, i) => at(i));
		expect(store.due(view).map((batch) => batch.tiles.length)).toEqual([MAX_TILES, 6]);
	});

	it('leaves out what it holds and what is on its way', () => {
		const store = new TileStore(() => 0);
		const [batch] = store.due([at(1), at(2)]);
		store.store(batch, answered(batch), '"a"');

		const [next] = store.due([at(1), at(2), at(3), at(4)], (tile) => tile.x === 3);
		expect(next.list).toBe('4.0');
		expect(store.due([at(2)])).toEqual([]);
		// The same tile of another level is another tile.
		expect(store.due([at(2, 0, 3)])).toHaveLength(1);
	});

	it('asks again once an answer is old, naming its ETag, and trusts it again when nothing changed', () => {
		let now = 0;
		const store = new TileStore(() => now, 1000);
		const [batch] = store.due([at(1), at(2)]);
		store.store(batch, answered(batch), '"a"');

		now = 999;
		expect(store.due([at(1), at(2)])).toEqual([]);
		now = 1000;
		const [again] = store.due([at(1), at(2)]);
		expect(again.etag).toBe('"a"');

		store.confirm(again);
		expect(store.due([at(1), at(2)])).toEqual([]);
	});

	it('names no ETag for another set of tiles, nor when one of them has a newer answer', () => {
		const store = new TileStore(() => 0);
		const [both] = store.due([at(1), at(2)]);
		store.store(both, answered(both), '"a"');
		store.expire();

		expect(store.due([at(1)])[0].etag).toBeNull();

		const [one] = store.due([at(1)]);
		store.store(one, answered(one), '"b"');
		store.expire();
		expect(store.due([at(1), at(2)])[0].etag).toBeNull();
		expect(store.due([at(1)])[0].etag).toBe('"b"');
	});

	it('still shows what expired, and drops the oldest answers when it is full', () => {
		const store = new TileStore(() => 0, 1000, 2);
		for (const x of [1, 2, 3]) {
			const [batch] = store.due([at(x)]);
			store.store(batch, answered(batch), null);
		}
		store.expire();
		expect(store.at(2).map((tile) => tile.x)).toEqual([2, 3]);
	});
});
