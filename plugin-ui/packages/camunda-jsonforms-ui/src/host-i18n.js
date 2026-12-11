// Shared by the native Camunda adapters and the single-form/Cockpit views.
// Standalone workflow presentation does not consume these catalogs.
export const hostMessages = {
  en: {
    loading: 'Loading…',
    loadingForms: 'Loading JSON Forms…',
    submitting: 'Submitting…',
    refresh: 'Refresh',
    restart: 'Restart',
    close: 'Close',
    dismiss: 'Dismiss notification',
    startInstance: 'Start an instance',
    openForm: 'Open form',
    openInstance: 'Open it',
    openInstanceLabel: 'Open process instance',
    activeTasks: 'Active JSON Forms tasks',
    userTask: 'User task',
    started: 'Started process instance {id}.',
    startAccepted: 'The start was accepted, but no instance id was returned.',
    noStartForm: 'This definition has no JSON Forms start form.',
    completed: 'Process completed.',
    unavailable: 'This process instance is unavailable.',
    suspended: 'This process instance is suspended. Reactivate it and refresh this tab.',
    noTasks: 'No active JSON Forms user tasks.',
    invalidTasks: 'Invalid task query response.',
    loadFailed: 'Unable to load JSON Forms ({status}).',
    configurationFailed: 'Unable to load JSON Forms configuration ({status}).',
    errorTitle: 'Unable to continue',
    suspendedTitle: 'Form suspended',
    form: 'Form',
    submitted: 'Form submitted.',
    draftChanged:
      'The form changed on the server. Your previous draft was discarded; review the refreshed values.',
    taskSuspended: 'This task is suspended. Refresh after it is reactivated.',
    definitionSuspended: 'This process definition is suspended. Refresh after it is reactivated.',
    unknownStart:
      'A process start may have been accepted. Reconcile its outcome before starting again.',
    missingInstanceId: 'The engine did not return a process instance id.',
    unauthenticated: 'Please sign in to continue.',
    forbidden: 'You do not have permission to perform this action.',
    network: 'The server could not be reached. Please try again.',
    server: 'The server could not complete the request.',
    invalidConfiguration: 'Invalid form configuration.',
    invalidFormKey: 'The form key is invalid or unsupported.',
    missingSchema: 'Unable to find the form schema.',
    missingUi: 'Unable to find the form UI.',
    invalidResource: 'Invalid form resource.',
    retrieveResource: 'Unable to retrieve the form resource.',
    invalidResponse: 'Invalid engine response.',
    retrieveData: 'Unable to retrieve form data.',
    unsupportedAction: 'Unsupported form action.',
  },
  de: {
    loading: 'Wird geladen…',
    loadingForms: 'JSON Forms wird geladen…',
    submitting: 'Wird gesendet…',
    refresh: 'Aktualisieren',
    restart: 'Neu starten',
    close: 'Schließen',
    dismiss: 'Hinweis schließen',
    startInstance: 'Instanz starten',
    openForm: 'Formular öffnen',
    openInstance: 'Öffnen',
    openInstanceLabel: 'Prozessinstanz öffnen',
    activeTasks: 'Aktive JSON-Forms-Aufgaben',
    userTask: 'Benutzeraufgabe',
    started: 'Prozessinstanz {id} wurde gestartet.',
    startAccepted: 'Der Start wurde angenommen, aber es wurde keine Instanz-ID zurückgegeben.',
    noStartForm: 'Diese Prozessdefinition hat kein JSON-Forms-Startformular.',
    completed: 'Prozess abgeschlossen.',
    unavailable: 'Diese Prozessinstanz ist nicht verfügbar.',
    suspended:
      'Diese Prozessinstanz ist ausgesetzt. Aktivieren Sie sie wieder und aktualisieren Sie diesen Tab.',
    noTasks: 'Keine aktiven Benutzeraufgaben mit JSON-Forms-Formularen.',
    invalidTasks: 'Ungültige Antwort auf die Aufgabenabfrage.',
    loadFailed: 'JSON Forms konnte nicht geladen werden ({status}).',
    configurationFailed: 'Die JSON-Forms-Konfiguration konnte nicht geladen werden ({status}).',
    errorTitle: 'Fortfahren nicht möglich',
    suspendedTitle: 'Formular ausgesetzt',
    form: 'Formular',
    submitted: 'Formular gesendet.',
    draftChanged:
      'Das Formular wurde auf dem Server geändert. Ihr bisheriger Entwurf wurde verworfen. Prüfen Sie die aktualisierten Werte.',
    taskSuspended:
      'Diese Aufgabe ist ausgesetzt. Aktualisieren Sie das Formular nach der erneuten Aktivierung.',
    definitionSuspended:
      'Diese Prozessdefinition ist ausgesetzt. Aktualisieren Sie das Formular nach der erneuten Aktivierung.',
    unknownStart:
      'Der Prozessstart wurde möglicherweise angenommen. Prüfen Sie das Ergebnis, bevor Sie erneut starten.',
    missingInstanceId: 'Die Engine hat keine Prozessinstanz-ID zurückgegeben.',
    unauthenticated: 'Bitte melden Sie sich an, um fortzufahren.',
    forbidden: 'Sie haben keine Berechtigung für diese Aktion.',
    network: 'Der Server konnte nicht erreicht werden. Bitte versuchen Sie es erneut.',
    server: 'Der Server konnte die Anfrage nicht abschließen.',
    invalidConfiguration: 'Ungültige Formularkonfiguration.',
    invalidFormKey: 'Der Formularschlüssel ist ungültig oder wird nicht unterstützt.',
    missingSchema: 'Das Formularschema wurde nicht gefunden.',
    missingUi: 'Die Formularoberfläche wurde nicht gefunden.',
    invalidResource: 'Ungültige Formularressource.',
    retrieveResource: 'Die Formularressource konnte nicht geladen werden.',
    invalidResponse: 'Ungültige Antwort der Engine.',
    retrieveData: 'Die Formulardaten konnten nicht geladen werden.',
    unsupportedAction: 'Nicht unterstützte Formularaktion.',
  },
};
export function hostMessage(locale, key, params = {}) {
  const language = String(locale || 'en')
    .replaceAll('_', '-')
    .toLowerCase()
    .split('-')[0];
  const text = hostMessages[language]?.[key] ?? hostMessages.en[key] ?? key;
  return text.replace(/\{(\w+)\}/g, (match, name) =>
    Object.hasOwn(params, name) ? String(params[name] ?? '') : match,
  );
}
function service(name) {
  try {
    return window.angular?.element(document.body).injector()?.get(name);
  } catch {
    return undefined;
  }
}
export function activeHostLocale(services = {}) {
  const translate = services.translate ?? service('$translate');
  return translate?.use() || document.documentElement.lang || navigator.language || 'en';
}
/** @public Used by the separately packaged Camunda Tasklist plugin. */
export function observeHostLocale(callback, services = {}) {
  let previous;
  const update = () => {
    const locale = activeHostLocale(services);
    if (locale !== previous) {
      previous = locale;
      callback(locale);
    }
  };
  const root = services.rootScope ?? service('$rootScope');
  const stop = root?.$on('$translateChangeSuccess', update);
  const observer = new MutationObserver(update);
  observer.observe(document.documentElement, { attributes: true, attributeFilter: ['lang'] });
  update();
  return () => {
    stop?.();
    observer.disconnect();
  };
}
