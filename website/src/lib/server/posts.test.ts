import { describe, expect, it } from 'vitest';
import { getPost, parsePost, posts, summaries } from './posts.ts';

describe('blog posts', () => {
	it('takes the slug from the file name without its date and reads the frontmatter', () => {
		const post = parsePost(
			'/src/content/blog/2026-01-05-hello-world.md',
			'---\ntitle: "Hi: there"\ndate: 2026-01-05\ntag: Release\n---\n# Body'
		);

		expect(post.slug).toBe('hello-world');
		expect(post.title).toBe('Hi: there');
		expect(post.tag).toBe('Release');
		expect(post.html).toContain('<h1>Body</h1>');
	});

	it('falls back to the date in the file name and the News tag', () => {
		const post = parsePost('/src/content/blog/2026-02-01-plain.md', 'Just text.');

		expect(post.date).toBe('2026-02-01');
		expect(post.tag).toBe('News');
		expect(post.title).toBe('plain');
	});

	it('loads every post in src/content/blog, newest first', () => {
		expect(posts.length).toBeGreaterThan(0);
		const dates = posts.map((post) => post.date);
		expect(dates).toEqual([...dates].sort().reverse());
		expect(getPost(posts[0]!.slug)).toBe(posts[0]);
	});

	it('leaves the html out of the summaries', () => {
		expect(summaries().every((summary) => !('html' in summary))).toBe(true);
	});
});
