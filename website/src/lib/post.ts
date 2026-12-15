export type PostSummary = {
	slug: string;
	title: string;
	date: string;
	tag: string;
	excerpt: string;
	/** A share image under static/, ideally 1200x630. */
	cover?: string;
};

export type Post = PostSummary & { html: string };
