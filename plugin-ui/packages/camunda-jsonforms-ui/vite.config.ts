import { coverage } from '../../coverage.config';
import { defineConfig } from 'vite-plus';
import { playwright } from '@vitest/browser-playwright';
import { svelte } from '@sveltejs/vite-plugin-svelte';
import tailwindcss from '@tailwindcss/vite';
import { fileURLToPath } from 'node:url';
const root = fileURLToPath(new URL('.', import.meta.url));
export default defineConfig({
  base: './',
  optimizeDeps: {
    noDiscovery: true,
    include: [
      'ajv/dist/compile/codegen',
      'ajv-keywords/dist/definitions/transform',
      'ajv-keywords/dist/definitions/dynamicDefaults',
      'ajv-i18n/localize',
      'ajv/dist/2020.js',
      'ajv',
      'ajv-errors',
      'ajv-formats',
      'ajv-i18n',
      'ajv-keywords',
      'dayjs/plugin/customParseFormat',
      'dayjs/plugin/customParseFormat.js',
      'dayjs/plugin/duration',
      'dayjs/plugin/localeData.js',
      'dayjs/plugin/localizedFormat.js',
      'dayjs/plugin/timezone',
      'dayjs/plugin/timezone.js',
      'dayjs/plugin/utc',
      'dayjs/plugin/utc.js',
      'lodash/capitalize',
      'lodash/cloneDeep',
      'lodash/cloneDeepWith',
      'lodash/debounce',
      'lodash/forOwn',
      'lodash/get',
      'lodash/isEmpty',
      'lodash/isEqual',
      'lodash/isObject',
      'lodash/isPlainObject',
      'lodash/merge',
      'lodash/mergeWith',
      'lodash/omit',
      'lodash/startCase',
      'lodash/template',
      'dayjs',
      'ractive',
      '@jsonforms/core',
      'tailwind-variants',
      'clsx',
      '@chobantonov/jsonforms-svelte-extended > markdown-it',
      '@chobantonov/jsonforms-svelte-extended > @marcbachmann/cel-js',
    ],
    exclude: [
      '@chobantonov/camunda-jsonforms',
      '@chobantonov/jsonforms-svelte',
      '@chobantonov/jsonforms-svelte-renderer-common',
      '@chobantonov/jsonforms-svelte-extended',
      '@chobantonov/jsonforms-svelte-shadcn',
      '@chobantonov/jsonforms-svelte-shadcn-extended',
      'monaco-editor',
    ],
  },
  plugins: [svelte({ emitCss: false }), tailwindcss()],
  resolve: {
    alias: {
      './ui/host-i18n.js': root + 'src/host-i18n.js',
      $lib: root + 'src/lib',
      '@jsonforms-svelte-shadcn-ui': root + 'src/lib/components/ui',
    },
    dedupe: ['svelte', '@jsonforms/core'],
  },
  define: { 'process.env.NODE_ENV': JSON.stringify('production') },
  test: {
    coverage: {
      ...coverage,
      allowExternal: true,
      include: [
        ...coverage.include,
        '../camunda-jsonforms-workflow/src/**/*.ts',
        '../camunda-jsonforms-form/src/**/*.ts',
      ],
    },
    include: ['tests/**/*.test.ts'],
    browser: { enabled: true, provider: playwright(), instances: [{ browser: 'chromium' }] },
  },
});
