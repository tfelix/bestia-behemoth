<script lang="ts">
	import { MISSING_PORTRAIT, portraitOf } from '#lib/art.ts';

	/** A species' picture on the game's parchment, filling its parent's width unless [size] is given. */
	let { species, size, unseen = false }: { species: string; size?: string; unseen?: boolean } = $props();

	const painted = $derived(portraitOf(species));
</script>

<span class="frame" style:width={size}>
	<img class:hidden={unseen && painted} class:silhouette={unseen && !painted} src={painted ?? MISSING_PORTRAIT} alt="" loading="lazy" decoding="async" />
</span>

<style>
	.frame {
		display: block;
		flex: none;
		width: 100%;
		aspect-ratio: 1;
		overflow: hidden;
		border-radius: 0.35rem;
		background: #e8dbbd;
	}

	img {
		display: block;
		width: 100%;
		height: 100%;
		object-fit: contain;
	}

	.silhouette {
		filter: brightness(0);
		opacity: 0.85;
	}

	/* A painting has no transparent ground to cut a silhouette from. */
	.hidden {
		filter: grayscale(1) brightness(0.35) blur(0.35rem);
		/* The blur fades out at the rim. */
		transform: scale(1.15);
	}
</style>
