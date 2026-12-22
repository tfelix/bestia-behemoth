import { describe, expect, it } from 'vitest';
import type { Service } from '#lib/api/model.ts';
import { nearestOfEachTrade, serviceName } from './services';

const shop = (id: string, business: string, x: number): Service => ({ id, kind: 'MERCHANT', business, x, y: 0, settlement: 'Hartford' });

describe('the trades of a town', () => {
	it('lists each trade once, with the shop nearest to where one stands', () => {
		const shops = [shop('1', 'baker', 100), shop('2', 'general_store', 40), shop('3', 'baker', 20), shop('4', 'baker', 70)];
		expect(nearestOfEachTrade(shops, { eastMetres: 90, northMetres: 0 }).map((it) => it.id)).toEqual(['1', '2']);
	});

	it('names a shop by its trade and its town', () => {
		expect(serviceName(shop('2', 'general_store', 0))).toBe('General store · Hartford');
	});
});
