import js from '@eslint/js';
import svelte from 'eslint-plugin-svelte';
import globals from 'globals';
import ts from 'typescript-eslint';
export default [
  {
    ignores: [
      '**/node_modules/**',
      '**/dist/**',
      'packages/*/lib/**',
      '.local-renderers/**',
      '.artifacts/**',
    ],
  },
  js.configs.recommended,
  ...ts.configs.recommended,
  ...svelte.configs.recommended,
  ...svelte.configs.prettier,
  { files: ['**/*.svelte.ts'], languageOptions: { parser: ts.parser } },
  {
    languageOptions: { globals: { ...globals.browser, ...globals.node } },
    rules: {
      '@typescript-eslint/no-explicit-any': 'off',
      '@typescript-eslint/no-unused-vars': ['error', { ignoreRestSiblings: true }],
    },
  },
  { files: ['**/*.ts', '**/*.svelte'], rules: { 'no-undef': 'off' } },
  { files: ['**/*.svelte'], languageOptions: { parserOptions: { parser: ts.parser } } },
  // These maps retain drafts and guard requests; mutating them must not trigger a render.
  { files: ['**/controller.svelte.ts'], rules: { 'svelte/prefer-svelte-reactivity': 'off' } },
];
