import { defineConfig } from 'vite-plus';
const generated = [
  '**/node_modules/**',
  '**/dist/**',
  '**/coverage/**',
  'packages/*/lib/**',
  'node/**',
  '.local-renderers/**',
  '.artifacts/**',
];
export default defineConfig({
  fmt: {
    singleQuote: true,
    svelte: {},
    associations: [{ files: ['*.svelte'], language: 'svelte' }],
    ignorePatterns: generated,
  },
  lint: { env: { browser: true, node: true }, ignorePatterns: generated },
});
