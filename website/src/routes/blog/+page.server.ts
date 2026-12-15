import { summaries } from '#lib/server/posts.ts';

export function load() {
	return { posts: summaries() };
}
