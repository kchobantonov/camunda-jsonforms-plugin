import { defineConfig } from 'vite-plus';
import { fileURLToPath } from 'node:url';

export default defineConfig({
  fmt: { singleQuote: true },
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
});
