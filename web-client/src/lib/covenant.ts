import { getJson } from '#lib/api/client.ts';
import type { CovenantBar, CovenantWatch } from '#lib/api/model.ts';
import { gameText } from '#lib/world.ts';

export function covenantWatch(): Promise<CovenantWatch> {
	return getJson<CovenantWatch>('/v1/web-client/covenant');
}

/** The Order's name as its badge in the game shows it: "Order of the Circle". */
export function orderName(order: string): string {
	return gameText(`ORDER_BADGE_${order}`);
}

/** How full the bar is, 0 to 100. Without a quota, in the Foothold, it stays empty. */
export function barPercent(bar: CovenantBar): number {
	if (bar.quota <= 0) return 0;
	return Math.min(100, Math.round((bar.score / bar.quota) * 100));
}

/** The bar's small print: last week's result and the points banked in this world. */
export function barDetails(bar: CovenantBar, ascendant: string[]): string {
	const details: string[] = [];
	if (bar.lastWeek) details.push(gameText(`COVENANT_LAST_${bar.lastWeek}`));
	details.push(gameText('COVENANT_ADVANTAGE_POINTS', bar.advantagePoints));
	if (ascendant.includes(bar.order)) details.push(gameText('COVENANT_ASCENDANT'));
	return details.join(' · ');
}

export function readingLine(watch: CovenantWatch): string {
	if (!watch.circleOpposes) return gameText('COVENANT_READING_NONE');
	return gameText('COVENANT_READING', orderName(watch.circleOpposes));
}
