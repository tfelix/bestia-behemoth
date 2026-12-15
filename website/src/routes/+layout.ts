// A static site: every page is rendered at build time and ships without JavaScript.
export const prerender = true;
export const csr = false;
// `/blog/` is written as blog/index.html, which Apache serves without any rewrite rules.
export const trailingSlash = 'always';
