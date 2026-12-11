import {
  activeHostLocale,
  hostMessage,
  observeHostLocale,
} from "./ui/host-i18n.js";
import { mountCockpit } from "./cockpit.js";
// Cockpit owns the surrounding UI; the loaded bundle registers only the form.
const bundle = new URL("./ui/camunda-jsonforms-form.js", import.meta.url);
const isJsonForm = (key) => {
  const params = new URLSearchParams(key?.split("?")[1]);
  return Boolean(params.get("deployment") || params.get("path"));
};
function intercept(api) {
  return {
    request(input, init) {
      const headers = new Headers(
        input instanceof Request ? input.headers : undefined,
      );
      new Headers(init?.headers).forEach((value, key) =>
        headers.set(key, value),
      );
      if (api.CSRFToken) headers.set("X-XSRF-TOKEN", api.CSRFToken);
      return [input, { ...init, headers }];
    },
  };
}
function mergeDefaults(base, override) {
  if (!override || typeof override !== "object" || Array.isArray(override))
    return override === undefined ? base : override;
  return Object.fromEntries(
    [...new Set([...Object.keys(base ?? {}), ...Object.keys(override)])]
      .filter((key) => !["__proto__", "prototype", "constructor"].includes(key))
      .map((key) => [key, mergeDefaults(base?.[key], override[key])]),
  );
}
export async function loadConfiguration(signal) {
  const response = await fetch(new URL("../../config", import.meta.url), {
    credentials: "same-origin",
    cache: "no-store",
    signal,
    headers: { Accept: "application/json" },
  });
  if (!response.ok)
    throw Object.assign(
      new Error(
        hostMessage(activeHostLocale(), "configurationFailed", {
          status: response.status,
        }),
      ),
      { messageKey: "configurationFailed", status: response.status },
    );
  return response.json();
}
export function configure(form, api, serverDefaults = {}) {
  form.url = api.engineApi.replace(/\/$/, "");
  form.locale = activeHostLocale();
  // Host configuration is optional and read per mount; fixed engine/session bindings win.
  const defaults = mergeDefaults(
    serverDefaults,
    window.camundaJsonFormsCockpit ?? {},
  );
  form.mode = defaults.mode ?? "light";
  form.config = {
    restrict: true,
    trim: false,
    enableFilterErrorsBeforeTouch: true,
    filterErrorKeywordsBeforeTouch: ["required"],
    ...defaults.config,
    jsonformsExtended: {
      ...defaults.config?.jsonformsExtended,
      security: {
        allowScriptEvaluation: true,
        ...defaults.config?.jsonformsExtended?.security,
      },
    },
  };
  for (const name of [
    "theme",
    "designSystem",
    "external",
    "rendererSettings",
    "readonly",
    "translations",
  ])
    if (defaults[name] !== undefined) form[name] = defaults[name];
  form.interceptors = [intercept(api)];
  form.nonce = document.querySelector("script[nonce],style[nonce]")?.nonce;
  form.addEventListener("handle-action", (event) => {
    const action = event.detail[0];
    if (action.action === "changeLang")
      action.callback = () => {
        form.locale = action.params.lang;
      };
    if (action.action === "toggleDarkMode")
      action.callback = () => {
        form.mode = form.mode === "dark" ? "light" : "dark";
      };
  });
}
// The factory also lets browser tests exercise the real adapter with the source UI.
export function createRenderer(
  loadUi = () => import(/* @vite-ignore */ bundle.href),
) {
  const disposers = new Set();
  const render = function (
    node,
    { api, processDefinitionId, processInstanceId },
    scope,
  ) {
    render.unmount();
    let disposed = false;
    let revision = 0;
    let view;
    const abort = new AbortController();
    const status = document.createElement("p");
    status.setAttribute("role", "status");
    let locale = activeHostLocale();
    let statusKey = "loadingForms";
    let statusParams = {};
    status.textContent = hostMessage(locale, "loadingForms");
    const stopLocale = observeHostLocale((value) => {
      locale = value;
      view?.update({ locale });
      if (!view)
        status.textContent = hostMessage(locale, statusKey, statusParams);
    });
    node.replaceChildren(status);
    async function json(path) {
      const response = await fetch(api.engineApi.replace(/\/$/, "") + path, {
        signal: abort.signal,
        credentials: "same-origin",
        headers: {
          "Accept-Language": locale,
          ...(api.CSRFToken ? { "X-XSRF-TOKEN": api.CSRFToken } : {}),
        },
      });
      if (!response.ok)
        throw Object.assign(
          new Error(
            hostMessage(locale, "loadFailed", { status: response.status }),
          ),
          { messageKey: "loadFailed", status: response.status },
        );
      return response.json();
    }
    const ready = Promise.all([loadUi(), loadConfiguration(abort.signal)]).then(
      async ([, defaults]) => {
        await customElements.whenDefined("camunda-jsonforms-form");
        if (disposed) return;
        view = mountCockpit(node, {
          definition: Boolean(processDefinitionId),
          locale,
          defaults: mergeDefaults(
            defaults,
            window.camundaJsonFormsCockpit ?? {},
          ),
          configureForm: (form) => configure(form, api, defaults),
          refresh,
          accepted(detail) {
            if (disposed || detail.stale) return;
            if (processDefinitionId) {
              const id = detail.instance?.id;
              view.update({
                notice: id ? "started" : "startAccepted",
                noticeParams: { id },
                instanceLink: id
                  ? "#/process-instance/" + encodeURIComponent(id) + "/runtime"
                  : undefined,
              });
            }
            void refresh(true);
          },
        });
      },
    );
    function refreshDiagram(completed = false) {
      if (!scope?.processData || !scope.$evalAsync) return;
      scope.$evalAsync(() => {
        if (disposed) return;
        if (completed) {
          // Cockpit decorates the cached activity tree in place. Clear its
          // children and rebuild the derived tree/maps without reloading the
          // runtime endpoint, which no longer exists after completion.
          const tree = scope.processData.$providers.get("activityInstances").get();
          if (!tree) return;
          tree.childActivityInstances = [];
          tree.childTransitionInstances = [];
          scope.processData.changed("activityInstanceTree");
        } else scope.processData.changed("activityInstances");
      });
    }
    async function refresh(updateDiagram = false) {
      const token = ++revision;
      try {
        await ready;
        if (disposed || token !== revision) return;
        view.update({ loading: true, error: "" });
        if (processDefinitionId) {
          const start = await json(
            `/process-definition/${encodeURIComponent(processDefinitionId)}/startForm`,
          );
          if (disposed || token !== revision) return;
          const supported = isJsonForm(start.key);
          view.update({
            loading: false,
            processDefinitionId: supported ? processDefinitionId : undefined,
            tasks: [],
            status: supported ? "" : "noStartForm",
          });
          return;
        }
        const instances = await json(
          `/process-instance?processInstanceIds=${encodeURIComponent(processInstanceId)}`,
        );
        if (!Array.isArray(instances))
          throw Object.assign(new Error(hostMessage(locale, "invalidResponse")), {
            messageKey: "invalidResponse",
          });
        const instance = instances[0];
        if (!instance) {
          const history = await json(
            `/history/process-instance/${encodeURIComponent(processInstanceId)}`,
          ).catch(() => undefined);
          if (disposed || token !== revision) return;
          view.update({
            loading: false,
            tasks: [],
            status: history?.endTime ? "completed" : "unavailable",
          });
          if (updateDiagram === true && history?.endTime) refreshDiagram(true);
          return;
        }
        if (instance.suspended) {
          if (!disposed && token === revision)
            view.update({ loading: false, tasks: [], status: "suspended" });
          return;
        }
        const tasks = await json(
          `/task?processInstanceId=${encodeURIComponent(processInstanceId)}`,
        );
        if (!Array.isArray(tasks))
          throw Object.assign(new Error(hostMessage(locale, "invalidTasks")), {
            messageKey: "invalidTasks",
          });
        for (const task of tasks)
          if (!task.formKey)
            task.formKey = (
              await json(`/task/${encodeURIComponent(task.id)}/form`)
            ).key;
        if (disposed || token !== revision) return;
        const supported = tasks
          .filter((task) => isJsonForm(task.formKey) && !task.suspended)
          .sort(
            (a, b) =>
              (b.priority ?? 0) - (a.priority ?? 0) ||
              (a.created ?? "").localeCompare(b.created ?? "") ||
              (a.taskDefinitionKey ?? "").localeCompare(
                b.taskDefinitionKey ?? "",
              ) ||
              a.id.localeCompare(b.id),
          );
        view.update({
          loading: false,
          tasks: supported,
          status: supported.length ? "" : "noTasks",
        });
        if (updateDiagram === true) refreshDiagram();
      } catch (error) {
        if (disposed || token !== revision) return;
        if (view)
          view.update({
            loading: false,
            error: error.messageKey ?? "loadFailed",
            errorParams: { status: error.status ?? "—" },
            tasks: [],
            processDefinitionId: undefined,
          });
        else {
          statusKey = error.messageKey ?? "loadFailed";
          statusParams = { status: error.status ?? "—" };
          status.textContent = hostMessage(locale, statusKey, statusParams);
          node.replaceChildren(status);
        }
      }
    }
    void refresh();
    const dispose = () => {
      if (disposed) return;
      disposed = true;
      abort.abort();
      stopLocale();
      view?.destroy();
      node.replaceChildren();
      disposers.delete(dispose);
    };
    disposers.add(dispose);
    return dispose;
  };
  render.unmount = () => {
    for (const dispose of disposers) dispose();
  };
  return render;
}
const definition = createRenderer();
const instance = createRenderer();
export default [
  {
    id: "jsonforms-definition",
    pluginPoint: "cockpit.processDefinition.runtime.tab",
    priority: 10,
    properties: { label: "JSON Forms" },
    render: definition,
    unmount: definition.unmount,
  },
  {
    id: "jsonforms-instance",
    pluginPoint: "cockpit.processInstance.runtime.tab",
    priority: 10,
    properties: { label: "JSON Forms" },
    render: instance,
    unmount: instance.unmount,
  },
];
