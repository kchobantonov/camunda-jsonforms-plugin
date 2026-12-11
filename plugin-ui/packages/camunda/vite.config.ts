import { coverage } from '../../coverage.config';
import { defineConfig } from 'vite-plus';
import { fileURLToPath } from 'node:url';
export default defineConfig({
  resolve: {
    alias: {
      // The Tomcat overlay supplies this asset at runtime; tests use its source.
      './ui/host-i18n.js': fileURLToPath(
        new URL('../camunda-jsonforms-ui/src/host-i18n.js', import.meta.url),
      ),
    },
  },
  test: { include: ['tests/**/*.test.ts'], environment: 'node', coverage },
});
