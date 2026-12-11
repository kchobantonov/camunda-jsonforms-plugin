import { hostMessage } from './ui/host-i18n.js';

// Cockpit owns all surrounding UI. Only the form has an isolated shadow root.
export function mountCockpit(node, options) {
  const model = { locale: options.locale ?? 'en', loading: true, tasks: [] };
  const host = document.createElement('div');
  host.className = 'jsonforms-cockpit';
  node.replaceChildren(host);
  const overlay = document.createElement('div');
  overlay.dataset.jsonformsCockpitOverlay = '';
  overlay.className = 'jsonforms-cockpit-overlay';
  overlay.hidden = true;
  const dialog = document.createElement('section');
  dialog.className = 'jsonforms-cockpit-drawer';
  dialog.setAttribute('role', 'dialog');
  dialog.setAttribute('aria-modal', 'true');
  dialog.tabIndex = -1;
  const header = document.createElement('header');
  header.className = 'jsonforms-cockpit-header';
  const heading = document.createElement('h3');
  const closeButton = button('', close);
  header.append(heading, closeButton);
  const panel = document.createElement('div');
  panel.className = 'jsonforms-cockpit-body';
  dialog.append(header, panel);
  overlay.append(dialog);
  document.body.append(overlay);
  let selected;
  let form;
  let submitting = false;
  let uncertainStart = false;
  let previousFocus;
  let previousOverflow;
  let cleanupForm;
  const t = (key, params = {}) => {
    const catalogs = options.defaults?.translations;
    const language = model.locale.replaceAll('_', '-').split('-')[0];
    const keyName = 'camundaForms.' + key;
    const message = catalogs?.[model.locale]?.[keyName] ?? catalogs?.[language]?.[keyName];
    return typeof message === 'string'
      ? message.replace(/\{(\w+)\}/g, (match, name) =>
          Object.hasOwn(params, name) ? String(params[name] ?? '') : match,
        )
      : hostMessage(model.locale, key, params);
  };
  function button(text, action, primary = false) {
    const element = document.createElement('button');
    element.type = 'button';
    element.className = 'btn btn-default' + (primary ? ' btn-primary' : '');
    element.textContent = text;
    element.addEventListener('click', action);
    return element;
  }
  function labels() {
    heading.textContent = selected?.name ?? t(selected ? 'userTask' : 'startInstance');
    dialog.setAttribute('aria-label', heading.textContent);
    closeButton.textContent = t('close');
    closeButton.disabled = submitting || uncertainStart;
  }
  function hide(restoreFocus = true) {
    if (!form) return;
    cleanupForm();
    form.remove();
    form = undefined;
    overlay.hidden = true;
    document.body.style.overflow = previousOverflow;
    if (restoreFocus && previousFocus?.isConnected) previousFocus.focus();
  }
  function close() {
    if (submitting || uncertainStart) return;
    hide();
    if (selected) options.refresh();
  }
  function show(task) {
    selected = task;
    submitting = false;
    uncertainStart = false;
    previousFocus = document.activeElement;
    previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    form = document.createElement('camunda-jsonforms-form');
    options.configureForm(form);
    form.locale = model.locale;
    if (task) form.taskId = task.id;
    else form.processDefinitionId = model.processDefinitionId;
    const busy = () => {
      submitting = true;
      labels();
    };
    const accepted = (event) => {
      submitting = false;
      if (event.detail.stale) {
        labels();
        return;
      }
      hide();
      options.accepted(event.detail);
    };
    const failed = (event) => {
      submitting = false;
      const description = event.detail[1];
      if (!task && description?.outcome === 'unknown') uncertainStart = true;
      labels();
      if (task && (description?.status === 404 || description?.kind === 'suspended')) {
        hide();
        options.refresh();
      }
    };
    form.addEventListener('submit-request', busy);
    form.addEventListener('submission-accepted', accepted);
    form.addEventListener('submit-error', failed);
    const current = form;
    cleanupForm = () => {
      current.removeEventListener('submit-request', busy);
      current.removeEventListener('submission-accepted', accepted);
      current.removeEventListener('submit-error', failed);
    };
    panel.replaceChildren(form);
    labels();
    overlay.hidden = false;
    closeButton.focus();
  }
  function keydown(event) {
    if (overlay.hidden) return;
    if (event.key === 'Escape') {
      // Let form popovers handle Escape before closing the surrounding drawer.
      if (event.defaultPrevented) return;
      event.preventDefault();
      close();
    }
    if (event.key === 'Tab') {
      const collect = (root) =>
        Array.from(root.querySelectorAll('*')).flatMap((element) => [
          ...(element.matches('button, input, select, textarea, a[href], [tabindex]') &&
          element.tabIndex >= 0 &&
          !element.disabled &&
          element.getClientRects().length
            ? [element]
            : []),
          ...(element.shadowRoot ? collect(element.shadowRoot) : []),
        ]);
      const focusable = collect(dialog);
      const active = event.composedPath()[0];
      if (!focusable.length) {
        event.preventDefault();
        dialog.focus();
      } else if (event.shiftKey && active === focusable[0]) {
        event.preventDefault();
        focusable.at(-1).focus();
      } else if (!event.shiftKey && active === focusable.at(-1)) {
        event.preventDefault();
        focusable[0].focus();
      }
    }
  }
  document.addEventListener('keydown', keydown);
  function render() {
    host.replaceChildren();
    for (const [key, className, params] of [
      [model.notice, 'alert alert-info', model.noticeParams],
      [model.error, 'alert alert-danger', model.errorParams],
    ]) {
      if (!key) continue;
      const alert = document.createElement('div');
      alert.className = className;
      alert.setAttribute('role', 'alert');
      alert.textContent = t(key, params);
      if (key === model.notice && model.instanceLink) {
        const link = document.createElement('a');
        link.href = model.instanceLink;
        link.textContent = t('openInstance');
        link.setAttribute('aria-label', t('openInstanceLabel'));
        alert.append(' ', link);
      }
      host.append(alert);
    }
    if (model.loading || model.status) {
      const status = document.createElement('p');
      status.setAttribute('role', 'status');
      status.textContent = t(model.loading ? 'loadingForms' : model.status);
      host.append(status);
    }
    if (model.processDefinitionId) {
      const start = button(t('startInstance'), () => show(), true);
      start.disabled = model.loading;
      host.append(start);
    } else if (model.tasks.length) {
      const table = document.createElement('table');
      table.className = 'table table-hover';
      table.setAttribute('aria-label', t('activeTasks'));
      const body = document.createElement('tbody');
      for (const task of model.tasks) {
        const row = document.createElement('tr');
        for (const text of [task.name ?? task.id, task.assignee ?? '']) {
          const cell = document.createElement('td');
          cell.textContent = text;
          row.append(cell);
        }
        const cell = document.createElement('td');
        cell.className = 'text-right';
        const open = button(t('openForm'), () => show(task));
        open.disabled = model.loading;
        cell.append(open);
        row.append(cell);
        body.append(row);
      }
      table.append(body);
      host.append(table);
    }
    if (!options.definition) {
      const refresh = button(t('refresh'), options.refresh);
      refresh.disabled = model.loading;
      host.append(refresh);
    }
    labels();
  }
  render();
  return {
    update(next) {
      Object.assign(model, next);
      if (form && next.locale) form.locale = next.locale;
      render();
    },
    destroy() {
      hide(false);
      document.removeEventListener('keydown', keydown);
      host.remove();
      overlay.remove();
    },
  };
}
