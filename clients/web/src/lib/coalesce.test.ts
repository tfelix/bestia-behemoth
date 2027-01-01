import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { coalesced } from './coalesce';

describe('coalesced', () => {
	beforeEach(() => void vi.useFakeTimers());
	afterEach(() => void vi.useRealTimers());

	it('runs once for requests that come close together', async () => {
		const work = vi.fn();
		const reload = coalesced(work);

		reload.request();
		reload.request();
		reload.request();
		expect(work).not.toHaveBeenCalled();
		await vi.advanceTimersByTimeAsync(1_000);

		expect(work).toHaveBeenCalledTimes(1);
	});

	it('runs once more for what came while it ran', async () => {
		let finish = () => {};
		const work = vi.fn(() => new Promise<void>((resolve) => (finish = resolve)));
		const reload = coalesced(work);

		reload.request();
		await vi.advanceTimersByTimeAsync(1_000);
		reload.request();
		reload.request();
		await vi.advanceTimersByTimeAsync(5_000);
		expect(work).toHaveBeenCalledTimes(1);

		finish();
		await vi.advanceTimersByTimeAsync(1_000);
		expect(work).toHaveBeenCalledTimes(2);
	});

	it('is quiet once cancelled', async () => {
		const work = vi.fn();
		const reload = coalesced(work);

		reload.request();
		reload.cancel();
		reload.request();
		await vi.advanceTimersByTimeAsync(5_000);

		expect(work).not.toHaveBeenCalled();
	});
});
