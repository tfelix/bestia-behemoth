const MIN_DELAY_MILLIS = 250;
/** On top, and different in every app: some events reach all of them in the same moment. */
const SPREAD_MILLIS = 750;

/** [request] asks for a run soon; [cancel] ends it for good. */
export type Coalesced = { request: () => void; cancel: () => void };

/** One run of [work] for all requests that come close together, and one more for those that came while it ran. */
export function coalesced(work: () => unknown): Coalesced {
	let timer: ReturnType<typeof setTimeout> | undefined;
	let isRunning = false;
	let isAskedAgain = false;
	let isCancelled = false;

	function request(): void {
		if (isCancelled) return;
		if (isRunning) isAskedAgain = true;
		else timer ??= setTimeout(run, MIN_DELAY_MILLIS + Math.random() * SPREAD_MILLIS);
	}

	async function run(): Promise<void> {
		timer = undefined;
		isRunning = true;
		try {
			await work();
		} finally {
			isRunning = false;
			if (isAskedAgain) {
				isAskedAgain = false;
				request();
			}
		}
	}

	function cancel(): void {
		isCancelled = true;
		clearTimeout(timer);
	}

	return { request, cancel };
}
