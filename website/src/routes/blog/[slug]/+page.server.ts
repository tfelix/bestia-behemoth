import { error } from '@sveltejs/kit';
import { getPost, posts } from '#lib/server/posts.ts';
import type { EntryGenerator, PageServerLoad } from './$types';

// Lists every post, so a post nothing links to yet is still written to build/.
export const entries: EntryGenerator = () => posts.map(({ slug }) => ({ slug }));

export const load: PageServerLoad = ({ params }) => {
	const post = getPost(params.slug);
	if (!post) error(404, 'Post not found');
	return { post };
};
