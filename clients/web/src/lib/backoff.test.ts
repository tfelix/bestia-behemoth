import { describe, expect, it } from 'vitest';
import { backoffMillis } from './backoff';

describe('backoffMillis', () => {
	it('doubles with every failure, up to a limit', () => {
		expect([1, 2, 3, 20].map((failures) => backoffMillis(failures, 0.5))).toEqual([1_000, 2_000, 4_000, 30_000]);
	});

	it('spreads apps that failed together', () => {
		expect(backoffMillis(1, 0)).toBe(500);
		expect(backoffMillis(1, 1)).toBe(1_500);
	});
});
