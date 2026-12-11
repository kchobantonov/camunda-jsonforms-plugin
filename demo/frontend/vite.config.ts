import { defineConfig, mergeConfig } from 'vite-plus';
import shared from '../../plugin-ui/vite.config';
import { fileURLToPath } from 'node:url';

export default mergeConfig(
  shared,
  defineConfig({
    build: {
      target: 'es2022',
      outDir: '../target/generated-resources/workflow',
      emptyOutDir: true,
      lib: {
        entry: fileURLToPath(new URL('./src/main.ts', import.meta.url)),
        formats: ['es'],
        fileName: () => 'workflow.js',
      },
    },
  }),
);
