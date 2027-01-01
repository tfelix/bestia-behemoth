/** Apart from the names, which every page loads: these texts are several times their size, and two pages show them. */
import descriptions from 'virtual:bestia-descriptions';

export function itemDescription(identifier: string): string | null {
	return descriptions[`${identifier.toUpperCase()}_DESC`] ?? null;
}

export function speciesDescription(identifier: string): string | null {
	return descriptions[`BESTIA_${identifier.toUpperCase()}_DESC`] ?? null;
}
