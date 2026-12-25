// enhanced-img declares only '*?enhanced'; an import that asks for width variants ends in this.
declare module '*&enhanced' {
	import type { Picture } from 'vite-imagetools';

	const value: Picture;
	export default value;
}
