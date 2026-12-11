import { afterEach, expect, it, vi } from 'vitest';

// Each loader runs in a fresh window: custom-element definitions cannot be removed.
afterEach(() => document.body.replaceChildren());

for (const [entry, tag, other] of [
  ['camunda-jsonforms-form', 'camunda-jsonforms-form', 'camunda-jsonforms-workflow'],
  ['camunda-jsonforms-workflow', 'camunda-jsonforms-workflow', 'camunda-jsonforms-form'],
]) {
  it(`${entry} registers its form tag and expected companion elements`, async () => {
    const frame = document.createElement('iframe');
    const source = new URL(`../../${entry}/src/index.ts`, import.meta.url).href;
    frame.srcdoc = `<script type="module">
      try {
        await import(${JSON.stringify(source)});
        document.body.dataset.ready = 'true';
      } catch (error) {
        document.body.dataset.error = String(error);
      }
    </script><body></body>`;
    document.body.append(frame);
    await vi.waitFor(
      () => {
        expect(frame.contentDocument?.body?.dataset.error).toBeUndefined();
        expect(frame.contentDocument?.body?.dataset.ready).toBe('true');
      },
      // A fresh iframe loads the full source graph, including cold Vite transforms on CI.
      { timeout: 45000 },
    );
    const registry = frame.contentWindow!.customElements;
    expect(registry.get(tag)).toBeDefined();
    expect(registry.get(other)).toBeUndefined();
    expect(Boolean(registry.get('camunda-jsonforms-appearance'))).toBe(
      entry === 'camunda-jsonforms-workflow',
    );
  }, 60000);
}
