const MAX_MILLIS = 30_000;

/**
 * How long to wait before the next try after [failures] in a row: 1 s, 2 s, 4 s and so on. Each app waits half to one
 * and a half times that, so those cut off together do not all come back together.
 */
export function backoffMillis(failures: number, random = Math.random()): number {
	return Math.min(1000 * 2 ** (failures - 1), MAX_MILLIS) * (0.5 + random);
}
