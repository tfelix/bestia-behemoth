import { describe, expect, it } from 'vitest';
import type { Fact } from '#lib/api/model.ts';
import { deed, factLabel, holders, onDay, ownTale, pick, tale } from './tales';

const fact = (given: Partial<Fact>): Fact => ({ kind: 'MOST_KILLS', holders: ['Ayla'], place: 1, ...given }) as Fact;

describe('tales', () => {
	it('names the master and tells the day in the calendar of the world', () => {
		const founded = fact({ kind: 'TOWN_FOUNDED', name: 'Ashfen', day: { year: 2, month: 3, day: 21 } });

		expect(tale(founded, 0)).toBe(
			'They say that Ayla was the first to found a town of their own, Ashfen, on the 21st day of the 3rd month of the 2nd year.'
		);
		expect(ownTale(founded)).toContain('You were the first to found a town of your own, Ashfen');
	});

	it('calls only the first town the first one', () => {
		expect(deed(fact({ kind: 'TOWN_FOUNDED', name: 'Ashfen', place: 3 }))).toBe('Ayla founded a town of their own, Ashfen');
	});

	it('gives no day to what lasted', () => {
		const held = fact({ kind: 'LONGEST_HELD_STRONGHOLD', name: 'Greywatch', amount: 96, day: { year: 2, month: 2, day: 2 } });

		expect(tale(held, 0)).toBe('They say that the guild Ayla held Greywatch for 96 days, longer than any other.');
	});

	it('says who did the most only of the one who did', () => {
		expect(deed(fact({ amount: 312 }))).toBe('Ayla slew 312 wild Bestias, more than anybody else');
		expect(deed(fact({ amount: 1, place: 2 }))).toBe('Ayla slew 1 wild Bestia');
		expect(ownTale(fact({ amount: 312, place: 0 }))).toBe('You slew 312 wild Bestias.');
	});

	it('tells of a deleted master without a name', () => {
		expect(holders(fact({ holders: [''] }))).toBe('a forgotten hero');
		expect(holders(fact({ holders: ['Ayla', '', 'Bran'] }))).toBe('Ayla, Bran and 1 other');
		expect(holders(fact({ holders: ['Ayla', 'Bran'] }))).toBe('Ayla and Bran');
	});

	it('counts the days of a month in words', () => {
		expect(onDay({ year: 1, month: 2, day: 11 })).toBe('on the 11th day of the 2nd month of the 1st year');
	});

	it('picks one fact of each kind and skips what it has no words for', () => {
		const facts = [fact({}), fact({ holders: ['Bran'] }), fact({ kind: 'SOMETHING_NEW' }), fact({ kind: 'CACHE_DUG' })];

		expect(pick(facts, 5, () => 0.5).map((f) => f.kind)).toEqual(['MOST_KILLS', 'CACHE_DUG']);
		expect(pick(facts, 1, () => 0.5)).toHaveLength(1);
		expect(factLabel('SOMETHING_NEW')).toBe('Something new');
	});
});
