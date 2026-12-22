import { describe, expect, it } from 'vitest';
import type { GameLogRow } from '#lib/api/model.ts';
import { logKindLabel, logQuery, logText, NO_SEARCH } from './gameLog';

const row = (given: Partial<GameLogRow>): GameLogRow => ({ id: 1, epochMs: 5, kind: 'ITEM', amount: 1, ...given }) as GameLogRow;

describe('game log', () => {
	it('asks only for what was filled in', () => {
		expect(logQuery(NO_SEARCH)).toBe('');
		expect(logQuery({ ...NO_SEARCH, master: ' Ayla ', kind: 'ITEM' })).toBe('master=Ayla&kind=ITEM');
		expect(logQuery(NO_SEARCH, { id: 7, epochMs: 99 })).toBe('beforeEpochMs=99&beforeId=7');
	});

	it('reads a time in the time zone of the GM', () => {
		const from = new Date(2026, 11, 22, 1, 30).getTime();

		expect(logQuery({ ...NO_SEARCH, from: '2026-12-22T01:30' })).toBe(`fromEpochMs=${from}`);
	});

	it('shows what a master gained and lost', () => {
		expect(logText(row({ item: 'apple', amount: -3, detail: 'Trade.finish' }))).toMatch(/^−3 Apple · Trade\.finish$/);
		expect(logText(row({ item: 'apple', amount: 2 }))).toBe('+2 Apple');
		expect(logText(row({ kind: 'LEVEL_UP', amount: 12, detail: 'KNIGHT' }))).toBe('level 12 · KNIGHT');
		expect(logKindLabel('GM_COMMAND')).toBe('GM command');
	});
});
