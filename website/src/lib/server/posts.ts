import { marked } from 'marked';
import type { Post, PostSummary } from '#lib/post.ts';

// Read at build time only: this module lives in lib/server, so neither marked nor the markdown reaches the browser.
const files = import.meta.glob<string>('/src/content/blog/*.md', { query: '?raw', import: 'default', eager: true });

const FRONTMATTER = /^---\r?\n([\s\S]*?)\r?\n---\r?\n?([\s\S]*)$/;
const DATE_PREFIX = /^\d{4}-\d{2}-\d{2}-/;

function readFrontmatter(block: string): Record<string, string> {
	const meta: Record<string, string> = {};
	for (const line of block.split(/\r?\n/)) {
		const colon = line.indexOf(':');
		if (colon <= 0) continue;
		const value = line.slice(colon + 1).trim();
		meta[line.slice(0, colon).trim()] = value.replace(/^["']|["']$/g, '');
	}
	return meta;
}

/** A post from `YYYY-MM-DD-slug.md`: the slug is the file name without its date. */
export function parsePost(path: string, raw: string): Post {
	const match = raw.match(FRONTMATTER);
	const meta = readFrontmatter(match?.[1] ?? '');
	const fileName = path.split('/').pop()!.replace(/\.md$/, '');
	const slug = fileName.replace(DATE_PREFIX, '');
	const post: Post = {
		slug,
		title: meta.title ?? slug,
		date: meta.date ?? fileName.slice(0, 10),
		tag: meta.tag ?? 'News',
		excerpt: meta.excerpt ?? '',
		html: marked.parse(match?.[2] ?? raw, { async: false })
	};
	if (meta.cover) post.cover = meta.cover;
	return post;
}

/** Newest first. */
export const posts: Post[] = Object.entries(files)
	.map(([path, raw]) => parsePost(path, raw))
	.sort((a, b) => b.date.localeCompare(a.date));

export function getPost(slug: string): Post | undefined {
	return posts.find((post) => post.slug === slug);
}

export function summaries(): PostSummary[] {
	return posts.map(({ html: _html, ...summary }) => summary);
}
