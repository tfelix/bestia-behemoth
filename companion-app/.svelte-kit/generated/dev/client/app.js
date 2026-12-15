export { matchers } from './matchers.js';

export const nodes = [
	() => import('./nodes/0'),
	() => import('./nodes/1'),
	() => import('./nodes/2'),
	() => import('./nodes/3'),
	() => import('./nodes/4'),
	() => import('./nodes/5'),
	() => import('./nodes/6'),
	() => import('./nodes/7'),
	() => import('./nodes/8'),
	() => import('./nodes/9'),
	() => import('./nodes/10'),
	() => import('./nodes/11'),
	() => import('./nodes/12'),
	() => import('./nodes/13'),
	() => import('./nodes/14'),
	() => import('./nodes/15'),
	() => import('./nodes/16'),
	() => import('./nodes/17'),
	() => import('./nodes/18'),
	() => import('./nodes/19')
];

export const server_loads = [];

export const dictionary = {
		"/": [3],
		"/auth/callback": [4],
		"/interregnum": [5],
		"/login": [6],
		"/masters": [18],
		"/m/[id]": [7,[2]],
		"/m/[id]/bag": [8,[2]],
		"/m/[id]/bestia": [9,[2]],
		"/m/[id]/board": [10,[2]],
		"/m/[id]/chat": [11,[2]],
		"/m/[id]/compendium": [12,[2]],
		"/m/[id]/diary": [13,[2]],
		"/m/[id]/mail": [14,[2]],
		"/m/[id]/map": [15,[2]],
		"/m/[id]/survey": [16,[2]],
		"/m/[id]/workshop": [17,[2]],
		"/settings": [19]
	};

export const hooks = {
	handleError: (({ kind, error }) => { if (kind === 'unknown') { console.error(error); } }),
	
	reroute: (() => {}),
	transport: {}
};

export const decoders = Object.fromEntries(Object.entries(hooks.transport).map(([k, v]) => [k, v.decode]));
export const encoders = Object.fromEntries(Object.entries(hooks.transport).map(([k, v]) => [k, v.encode]));

export const hash = false;

export const decode = (type, value) => decoders[type](value);

export const get_error_template = () => import('../shared/error-template.js').then(m => m.default);