import { summaries } from '#lib/server/posts.ts';

export function load() {
	return { latestPosts: summaries().slice(0, 3) };
}
