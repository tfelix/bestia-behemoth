/**
 * [title], over [lines] if there are any, as the content of a Leaflet tooltip. An element rather than a string, so
 * that a name shows exactly as it is written.
 */
export function label(title: string, lines: readonly string[] = []): HTMLElement {
	if (lines.length === 0) return text('div', title);

	const block = document.createElement('div');
	block.append(text('strong', title), ...lines.map((line) => text('div', line)));
	return block;
}

function text(tag: string, content: string): HTMLElement {
	return Object.assign(document.createElement(tag), { textContent: content });
}
