import { describe, expect, it } from 'vitest';
import { barDetails, barPercent, orderName, readingLine } from './covenant';

describe('covenant', () => {
	const eternity = { order: 'ETERNITY', score: 52, quota: 44, lastWeek: 'EXCEEDED', advantagePoints: 9 };

	it('names an Order as its badge in the game does', () => {
		expect(orderName('CIRCLE')).toBe('Order of the Circle');
	});

	it('fills a bar toward its quota, never past it, and leaves it empty in the Foothold', () => {
		expect(barPercent({ ...eternity, score: 22 })).toBe(50);
		expect(barPercent(eternity)).toBe(100);
		expect(barPercent({ ...eternity, quota: 0 })).toBe(0);
	});

	it("tells last week's result, the banked points and an Ascendancy everywhere", () => {
		expect(barDetails(eternity, ['ETERNITY'])).toBe('last week: exceeded · 9 Advantage Points · Ascendant everywhere');
		expect(barDetails({ ...eternity, lastWeek: undefined }, [])).toBe('9 Advantage Points');
	});

	it('says whom the Circle opposes this week', () => {
		const watch = { week: 5, foothold: false, bars: [], ascendant: [] };
		expect(readingLine({ ...watch, circleOpposes: 'CHAOS' })).toBe('The Circle opposes the Order of Chaos this week.');
		expect(readingLine(watch)).toBe('The Circle opposes nobody this week.');
	});
});
