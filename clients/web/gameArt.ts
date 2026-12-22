import { readFileSync, readdirSync } from 'node:fs';
import { basename } from 'node:path';
import { fileURLToPath } from 'node:url';
import type { Plugin } from 'vite';

const GODOT = fileURLToPath(new URL('../godot/src/', import.meta.url)).replaceAll('\\', '/');
const MODULE = 'virtual:bestia-art';

export type Skill = { name: string; tree: string; maxLevel: number; icon: string };

/** Pictures by server identifier (skills by id), each a path in the game client's project. */
export type GameArt = { items: Record<string, string>; portraits: Record<string, string>; skills: Record<number, Skill> };

/**
 * Which picture belongs to what, from the game client's own resources: an item, species or skill added to the game
 * brings its picture along, and one that shares another's picture (every card does) is resolved as the game does it.
 */
export function readGameArt(): GameArt {
	const art: GameArt = { items: {}, portraits: {}, skills: {} };

	for (const item of resources('Game/Item/DB')) {
		art.items[item.text('name_key').toLowerCase()] = item.texture('icon') ?? item.fail('icon');
	}
	for (const species of resources('Game/Bestia/DB')) {
		const portrait = species.texture('portrait');
		if (portrait) art.portraits[species.text('name_key').replace(/^BESTIA_/, '').toLowerCase()] = portrait;
	}
	for (const skill of resources('Game/Attack/DB')) {
		// Only the skills a master learns: those in a tree, without the guild's.
		if (!skill.has('tree') || skill.text('tree') === 'GUILD') continue;
		art.skills[Number(skill.raw('skill_id'))] = {
			name: skill.text('name'),
			tree: skill.text('tree'),
			// Godot leaves a field out that has its default, which is 1 here.
			maxLevel: skill.has('max_level') ? Number(skill.raw('max_level')) : 1,
			icon: skill.texture('icon') ?? skill.fail('icon')
		};
	}
	return art;
}

export function artFile(path: string): string {
	return GODOT + path;
}

/** The pictures as URLs in `virtual:bestia-art`. */
export function gameArt(): Plugin {
	let serving = false;

	return {
		name: 'bestia-art',
		configResolved(config) {
			serving = config.command === 'serve';
		},
		resolveId(id) {
			return id === MODULE ? '\0' + MODULE : null;
		},
		load(id) {
			if (id !== '\0' + MODULE) return null;

			const art = readGameArt();
			const imports = new Map<string, string>();
			// The dev server gets plain URLs: an import per picture would be a thousand requests before the first page.
			const url = (path: string): string => {
				if (serving) return JSON.stringify('/@fs/' + artFile(path));
				if (!imports.has(path)) imports.set(path, `p${imports.size}`);
				return imports.get(path)!;
			};
			const table = (entries: Record<string, string>) =>
				`{${Object.entries(entries).map(([key, path]) => `${JSON.stringify(key)}:${url(path)}`)}}`;
			const skills = Object.entries(art.skills).map(([key, { icon, ...skill }]) => `${key}:{...${JSON.stringify(skill)},icon:${url(icon)}}`);

			const body = `export const items = ${table(art.items)};
export const portraits = ${table(art.portraits)};
export const skills = {${skills}};`;
			// no-inline: Vite would otherwise put every small picture into the script itself, 2.4 MB of it.
			return [...imports].map(([path, name]) => `import ${name} from ${JSON.stringify(artFile(path) + '?url&no-inline')};`).join('\n') + '\n' + body;
		}
	};
}

function resources(directory: string): Resource[] {
	return readdirSync(GODOT + directory)
		.filter((file) => file.endsWith('.tres'))
		.map((file) => new Resource(basename(file), readFileSync(`${GODOT}${directory}/${file}`, 'utf8')));
}

/** The few lines of a Godot text resource that are needed here. */
class Resource {
	constructor(
		private readonly file: string,
		private readonly source: string
	) {}

	has(field: string): boolean {
		return this.value(field) !== undefined;
	}

	raw(field: string): string {
		return this.value(field) ?? this.fail(field);
	}

	text(field: string): string {
		return this.raw(field).replace(/^"|"$/g, '');
	}

	/** The path of the texture in [field], or undefined when it has none. */
	texture(field: string): string | undefined {
		const id = /^ExtResource\("([^"]+)"\)$/.exec(this.value(field) ?? '')?.[1];
		if (!id) return undefined;
		const line = this.source.split('\n').find((it) => it.startsWith('[ext_resource') && it.includes(` id="${id}"`));
		return /path="res:\/\/([^"]+)"/.exec(line ?? '')?.[1] ?? this.fail(field);
	}

	fail(field: string): never {
		throw new Error(`${this.file} has no usable ${field}`);
	}

	private value(field: string): string | undefined {
		return new RegExp(`^${field} = (.*?)\\r?$`, 'm').exec(this.source)?.[1];
	}
}
