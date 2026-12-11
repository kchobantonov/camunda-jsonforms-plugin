<script lang="ts">
  import { ButtonRenderer } from '@chobantonov/jsonforms-svelte-shadcn-extended';
  import type { RendererProps } from '@chobantonov/jsonforms-svelte-renderer-common';
  import type { ButtonElement } from '@chobantonov/jsonforms-svelte-extended';
  const props: RendererProps<ButtonElement> = $props();
</script>

<!-- Preserve the focused editor until the renderer flushes its pending value.
     Blur-time validation can otherwise move the button between mouse down/up. -->
<div role="presentation" onmousedowncapture={(event) => event.preventDefault()}>
  <ButtonRenderer {...props} />
</div>
