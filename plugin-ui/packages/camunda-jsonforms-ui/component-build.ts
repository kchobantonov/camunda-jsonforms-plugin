import { mergeConfig } from 'vite-plus';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import shared from './vite.config';

export function componentBuild(moduleUrl: string, tag: string) {
  const root = fileURLToPath(new URL('.', moduleUrl));
  const types = fileURLToPath(new URL('./types/', import.meta.url));
  return mergeConfig(shared, {
    plugins: [
      {
        name: 'component-types-and-assets',
        generateBundle(_options, bundle) {
          this.emitFile({
            type: 'asset',
            fileName: 'host-i18n.js',
            source: readFileSync(
              fileURLToPath(new URL('./src/host-i18n.js', import.meta.url)),
              'utf8',
            ),
          });
          for (const file of [
            'element.d.ts',
            'appearance.d.ts',
            'index.d.ts',
            ...(tag === 'camunda-jsonforms-workflow' ? ['define.d.ts'] : []),
          ]) {
            let source = readFileSync(types + file, 'utf8');
            if (file === 'index.d.ts' && tag === 'camunda-jsonforms-workflow')
              source += `\nexport { registerAppearanceElement } from './appearance.js';\n`;
            if (file === 'index.d.ts')
              source += `\nimport type { CamundaElement } from './element.js';\ndeclare global { interface HTMLElementTagNameMap { '${tag}': CamundaElement; } }\n`;
            this.emitFile({ type: 'asset', fileName: 'types/' + file, source });
          }
          this.emitFile({
            type: 'asset',
            fileName: 'asset-manifest.json',
            source: JSON.stringify(
              [
                ...Object.keys(bundle),
                'host-i18n.js',
                'types/element.d.ts',
                'types/appearance.d.ts',
                'types/index.d.ts',
                ...(tag === 'camunda-jsonforms-workflow' ? ['types/define.d.ts'] : []),
                'asset-manifest.json',
              ].sort(),
            ),
          });
        },
      },
    ],
    build: {
      outDir: root + 'dist',
      sourcemap: true,
      lib: {
        entry:
          tag === 'camunda-jsonforms-workflow'
            ? { [tag]: root + 'src/index.ts', define: root + 'src/define.ts' }
            : { [tag]: root + 'src/index.ts' },
        formats: ['es'],
        fileName: (_format, entryName) => entryName + '.js',
      },
      rolldownOptions: {
        output: {
          chunkFileNames: 'chunks/[name]-[hash].js',
          assetFileNames: 'assets/[name]-[hash][extname]',
        },
      },
    },
  });
}
