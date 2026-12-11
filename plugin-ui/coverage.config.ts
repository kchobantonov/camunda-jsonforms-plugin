// Shared report format; reports measure authored code, not vendored shadcn primitives.
export const coverage = {
  provider: 'v8' as const,
  reporter: ['text-summary', 'html', 'lcov', 'json-summary'] as const,
  reportsDirectory: './coverage',
  include: ['src/**/*.{ts,js,svelte}'],
  exclude: ['src/lib/components/ui/**', 'src/locales/**', 'src/**/*.d.ts'],
};
