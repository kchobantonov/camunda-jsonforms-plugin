// Host actions for the Svelte JSON Forms custom elements.
export const onHandleAction = (customEvent) => {
  const event = customEvent instanceof CustomEvent ? customEvent.detail[0] : customEvent;
  const host = event.$el?.getRootNode()?.host;
  if (!host) return;
  if (event.action === 'changeLang') event.callback = () => { host.locale = event.params.lang; };
  else if (event.action === 'toggleDarkMode') event.callback = () => { host.mode = host.mode === 'dark' ? 'light' : 'dark'; };
};
