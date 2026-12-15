import lists from 'virtual:bestia-word-lists';
import { WordFilter } from '#lib/wordFilter.ts';

const KEY = 'bestia.chatFilter';

const filter = new WordFilter(lists);

/** Whether this browser masks bad words in what other players wrote. On unless the player turned it off here. */
export const chatFilter = $state({ on: remembered() });

export function setChatFilter(on: boolean) {
	chatFilter.on = on;
	try {
		localStorage.setItem(KEY, on ? 'on' : 'off');
	} catch {
		// Storage can be blocked; the choice then holds until the app is closed.
	}
}

/** [text] as the player wants to read it. Read in a template, so a flipped switch shows at once. */
export function shown(text: string): string {
	return chatFilter.on ? filter.mask(text) : text;
}

function remembered(): boolean {
	try {
		return localStorage.getItem(KEY) !== 'off';
	} catch {
		return true;
	}
}
