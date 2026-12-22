import missing from '../../../godot/src/Game/Bestia/missing_portrait.png?url';
import { items, portraits, skills } from 'virtual:bestia-art';

/** Undefined for an item this build of the app does not know yet. */
export function itemIcon(identifier: string): string | undefined {
	return items[identifier.toLowerCase()];
}

/** The painted picture of a species, or undefined while it has none. */
export function portraitOf(identifier: string): string | undefined {
	return portraits[identifier.toLowerCase()];
}

export const MISSING_PORTRAIT: string = missing;

export function skillOf(id: number) {
	return skills[id];
}

const mapIcons = import.meta.glob('../../../godot/src/Game/UI/Map/Icons/*.png', { query: '?url', import: 'default', eager: true }) as Record<
	string,
	string
>;

/** The game's icon for a map service (`service_inn`) or marker (`marker_mark`). */
export function mapIcon(name: string): string | undefined {
	return mapIcons[`../../../godot/src/Game/UI/Map/Icons/${name}.png`];
}
