<script lang="ts">
  import * as Card from './lib/components/ui/card';
  import * as NativeSelect from './lib/components/ui/native-select';
  import * as Slider from './lib/components/ui/slider';
  import * as Alert from './lib/components/ui/alert';
  import { Input } from './lib/components/ui/input';
  import { Textarea } from './lib/components/ui/textarea';
  import { Label } from './lib/components/ui/label';
  import { Button } from './lib/components/ui/button';
  import {
    designSystemStyles,
    designSystemThemes,
    designSystemRadii,
    designSystemFonts,
    buildShadcnDesignSystemCss,
  } from '@chobantonov/jsonforms-svelte-shadcn';
  import { appearanceProperties, type AppearanceValue } from './appearance-model';
  import { isolatedStyles } from './styles';
  import css from './styles.css?inline';
  let {
    model,
    change,
    reset,
  }: { model: { value: AppearanceValue; message: string }; change: () => void; reset: () => void } =
    $props();
  let copied = $state('');
  const baseStyles = isolatedStyles(css);
  const styles = $derived(
    baseStyles +
      '\n' +
      isolatedStyles(
        buildShadcnDesignSystemCss(
          model.value.designSystem,
          '[data-theme]',
          "[data-theme][data-mode='dark']",
        ),
      ),
  );
  const embed = $derived(
    '<camunda-jsonforms-workflow\n' +
      Object.entries({
        ...appearanceProperties(model.value),
        config: { enableFilterErrorsBeforeTouch: model.value.showErrors === 'visited' },
      })
        .map(
          ([key, value]) =>
            `  ${key.replace(/[A-Z]/g, (c) => '-' + c.toLowerCase())}='${(typeof value === 'string' ? value : JSON.stringify(value)).replaceAll('&', '&amp;').replaceAll("'", '&#39;').replaceAll('<', '&lt;')}'`,
        )
        .join('\n') +
      '\n></camunda-jsonforms-workflow>',
  );
  type SelectField = {
    key: string;
    label: string;
    options: readonly { value: string; label: string }[];
  };
  type UpdateSelect = (value: string) => void;
  const selects = [
    {
      key: 'mode',
      label: 'Mode',
      options: [
        ['system', 'System'],
        ['light', 'Light'],
        ['dark', 'Dark'],
      ],
    },
    {
      key: 'locale',
      label: 'Language',
      options: [
        ['en', 'English'],
        ['bg', 'Български'],
      ],
    },
    {
      key: 'density',
      label: 'Density',
      options: [
        ['comfortable', 'Comfortable'],
        ['compact', 'Compact'],
      ],
    },
    {
      key: 'showErrors',
      label: 'Show errors',
      options: [
        ['visited', 'After a field is visited'],
        ['always', 'Immediately'],
      ],
    },
    {
      key: 'validationMode',
      label: 'Validation',
      options: [
        ['ValidateAndShow', 'Show validation errors'],
        ['ValidateAndHide', 'Hide validation errors'],
        ['NoValidation', 'No client validation'],
      ],
    },
    {
      key: 'errorDisplay',
      label: 'Submit errors',
      options: [
        ['inline', 'In the form'],
        ['none', 'Handle outside the form'],
      ],
    },
    {
      key: 'errorPlacement',
      label: 'Notice placement',
      options: [
        ['top', 'Above the form'],
        ['bottom', 'Below the form'],
      ],
    },
  ].map((field) => ({
    ...field,
    options: field.options.map(([value, label]) => ({ value, label })),
  }));
  const designSelects = [
    { key: 'style', label: 'Preset', options: designSystemStyles },
    { key: 'theme', label: 'Theme', options: designSystemThemes },
    { key: 'radius', label: 'Corner radius', options: designSystemRadii },
    { key: 'font', label: 'Font', options: designSystemFonts },
  ];
</script>

{#snippet selectField(field: SelectField, value: string, update: UpdateSelect)}
  <div class="space-y-2">
    <Label for={field.key}>{field.label}</Label>
    <NativeSelect.Root
      id={field.key}
      class="w-full"
      {value}
      onchange={(event) => {
        update(event.currentTarget.value);
        change();
      }}
    >
      {#each field.options as option (option.value)}
        <NativeSelect.Option value={option.value}>{option.label}</NativeSelect.Option>
      {/each}
    </NativeSelect.Root>
  </div>
{/snippet}

<svelte:element this={"style"}>{styles}</svelte:element>
<div
  class="camunda-form"
  data-theme={model.value.designSystem.theme}
  data-style={model.value.designSystem.style}
  data-mode={model.value.mode}
>
  <Card.Root>
    <Card.Header
      ><Card.Title>Appearance</Card.Title><Card.Description
        >Changes apply to the current form without reloading it.</Card.Description
      ></Card.Header
    >
    <Card.Content class="space-y-5">
      {#if model.message}<Alert.Root
          ><Alert.Description>{model.message}</Alert.Description></Alert.Root
        >{/if}
      {#each designSelects as field (field.key)}
        {@render selectField(field, String(model.value.designSystem[field.key]), (value) => {
          model.value.designSystem[field.key] = value;
        })}
      {/each}
      {#each selects as field (field.key)}
        {@render selectField(
          field,
          String(model.value[field.key as keyof AppearanceValue]),
          (value) => {
            Object.assign(model.value, { [field.key]: value });
          },
        )}
      {/each}
      <div class="space-y-2">
        <Label for="primary-color">Primary colour override</Label>
        <div class="flex items-center gap-2">
          <Input
            id="primary-color"
            type="color"
            value={model.value.primaryColor || '#1677ff'}
            onchange={(event) => {
              model.value.primaryColor = event.currentTarget.value;
              change();
            }}
          /><Button
            variant="outline"
            onclick={() => {
              model.value.primaryColor = '';
              change();
            }}>Use theme</Button
          >
        </div>
      </div>
      <div class="space-y-3">
        <Label for="font-size">Font size · {model.value.fontSize}px</Label><Slider.Root
          id="font-size"
          aria-label="Font size"
          type="single"
          min={12}
          max={22}
          step={1}
          value={model.value.fontSize}
          onValueChange={(value) => {
            model.value.fontSize = value;
            change();
          }}
        />
      </div>
      <div class="space-y-2">
        <Label for="custom-style">Custom CSS</Label><Textarea
          id="custom-style"
          value={model.value.customStyle}
          oninput={(event) => {
            model.value.customStyle = event.currentTarget.value;
            change();
          }}
          placeholder={'.camunda-form { padding: 24px; }'}
        />
      </div>
      <div class="space-y-2">
        <Label for="embed">Embed with these settings</Label><Textarea
          id="embed"
          readonly
          value={embed}
          class="h-48 min-h-0 font-mono"
          style="field-sizing: fixed"
        /><Button
          variant="outline"
          onclick={async () => {
            try {
              await navigator.clipboard.writeText(embed);
              copied = 'Copied';
            } catch {
              copied = 'Select the embed code and copy it.';
            }
          }}>Copy</Button
        ><span role="status">{copied}</span>
      </div>
    </Card.Content>
    <Card.Footer><Button variant="outline" onclick={reset}>Reset</Button></Card.Footer>
  </Card.Root>
</div>
