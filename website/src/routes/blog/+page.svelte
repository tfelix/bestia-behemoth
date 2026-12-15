<script lang="ts">
	import PageMeta from '#lib/components/PageMeta.svelte';
	import PostCard from '#lib/components/PostCard.svelte';

	let { data } = $props();
</script>

<PageMeta
	title="Blog — Bestia News, Changes & Releases"
	description="News, devlogs, changelogs and releases for the open-source MMORPG Bestia."
	path="/blog/"
/>

<main>
	<p class="eyebrow">Chronicles</p>
	<h1>News from the Rift</h1>
	<div class="posts">
		{#each data.posts as post (post.slug)}
			<PostCard {post} large />
		{/each}
	</div>
</main>

<style>
	main {
		max-width: 48rem;
		margin-inline: auto;
		padding: 9rem 1.5rem 6rem;
	}

	h1 {
		margin-top: 0.75rem;
		font-size: 3rem;
		line-height: 1;
	}

	.posts {
		display: flex;
		flex-direction: column;
		gap: 1.5rem;
		margin-top: 3rem;
	}
</style>
