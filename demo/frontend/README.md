# Demo host TypeScript

This private frontend belongs only to the Java demo. `plugin` and `plugin-ui`
do not depend on it. The authored page and CSS live in
`src/main/resources/static/workflow` in the demo project.

Maven builds this TypeScript into `target/generated-resources/workflow/workflow.js`,
copies it beside the page, and copies the complete built
`camunda-jsonforms-workflow/dist` into `static/workflow/component`.
The workflow bundle registers the workflow and appearance elements. The page
shows four process choices, a session login for secured processes, and the active
workflow beside its appearance settings. Credentials are sent only to the login
endpoint, never saved in browser storage. Camunda's webapp session is shared with
Tasklist/Cockpit; session REST writes include the workflow CSRF header. Basic
credentials remain supported for external REST clients.

Build the UI packages first, then run `mvn package` from the repository root.
For host-only iteration, run `pnpm install --frozen-lockfile` and `pnpm build`
in this directory, then re-copy resources with the demo Maven build.

Run `pnpm test:integration` against the running Java demo (default
`http://localhost:8080`). Set `CAMUNDA_DEMO_URL`, `CAMUNDA_DEMO_USER` and
`CAMUNDA_DEMO_PASSWORD` as needed. The check covers parallel workflow tasks,
suspension recovery, Cockpit tabs, and Tasklist start/task form dismissal.
Screenshots go to `demo/target/browser-smoke`.

The anonymous demo uses native `TASK_WORK` grants, strict form validation, and a
REST allowlist. Task resolve/error/escalation require the action guard; raw
variable writes are denied for guests. See [task action validation](../../docs/task-action-validation.md)
for configuration, schema contracts, administrator access and the shared-identity limitation.

The demo also enables [task submission snapshots](../../docs/submission-audit.md).
Typed metadata is stored as JSON in `__jsonformsSubmission`; native values are
copied to task-local variables under their original names. `password` and
`accessToken` are excluded from those local copies.

Run `pnpm test:workflow` against the Java demo to check all four choices, login and
logout, direct starts, live appearance without engine requests, and dismissing a
stale-task notice. It writes menu, login and appearance screenshots to the same
browser-smoke artifact directory. The two public definitions alone receive guest
grants; the public task-first definition alone permits anonymous direct starts.
