# Release procedure: Maven, npm and Docker

This is the maintainer runbook for one coordinated Camunda JSON Forms release.
Run repository commands from the repository root unless stated otherwise.

[Project overview](../README.md) · [Server package](../plugin/README.md) · [Workflow package](../plugin-ui/packages/camunda-jsonforms-workflow/README.md) · [Quality checks](../config/README.md)

## 1. Release contents and versions

Use one integration version, such as `0.0.1`, and one Git tag, `v0.0.1`.
The Camunda runtime version is independent and comes from `camunda.platform.version`
in the parent POM (`7.24.0` in the initial release).

| Registry | Released artifacts |
| --- | --- |
| Maven Central | `io.github.kchobantonov:camunda-jsonforms-plugin:0.0.1`, its parent POM, and the build-order `plugin-ui` POM |
| npm | `@chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent@0.0.1` |
| Docker Hub | `kchobantonov/camunda-bpm-platform-jsonforms:tomcat-7.24.0-jsonforms-0.0.1` |
| Docker Hub | The same image tag with `-history` |
| Docker Hub | The same image tag with `-history-keycloak` |

The demo and coverage Maven modules are excluded from Central. The form component,
TypeScript core and shared UI packages are private npm implementation packages;
their code is bundled in the published products. Publish the prepared standalone
workflow tarball, whose manifest has no workspace/runtime package dependencies.

The current automation supports stable `x.y.z` release versions and
`x.y.z-SNAPSHOT` development versions. Release tags containing prerelease qualifiers
are not supported by the current workflow. Never move a published release tag or
reuse a version for different source.

## 2. One-time account and repository setup

### Maven Central

Verify the `io.github.kchobantonov` namespace in the Central Portal. New
GitHub-backed namespaces use `io.github.*`; the Java package prefix matches it.
See [namespace registration](https://central.sonatype.org/register/namespace/).

The parent POM supplies project/developer/SCM/license metadata. The release profile
attaches sources, Javadoc and GPG signatures; the Central plugin generates checksums.
Publish the signing key's public key to a supported keyserver before a real release.
See [Central requirements](https://central.sonatype.org/publish/requirements/),
[GPG setup](https://central.sonatype.org/publish/requirements/gpg/), and
[Portal Maven publishing](https://central.sonatype.org/publish/publish-portal-maven/).

### GitHub Actions and Docker Hub

Create the GitHub environment `release`. Configure these secrets there, or as
repository secrets available to its jobs:

| Secret | Value |
| --- | --- |
| `CENTRAL_USERNAME` | Central Portal token username |
| `CENTRAL_PASSWORD` | Central Portal token password |
| `MAVEN_GPG_PRIVATE_KEY` | ASCII-armored signing private key |
| `MAVEN_GPG_PASSPHRASE` | Signing key passphrase |
| `DOCKERHUB_USERNAME` | Account allowed to push to the image repository |
| `DOCKERHUB_TOKEN` | Docker Hub access token with the required push access |

Create `kchobantonov/camunda-bpm-platform-jsonforms` on Docker Hub. Enable GitHub
Actions permission to create pull requests so release preparation can open its PR.
Any configured environment reviewers or branch protections also apply.

### npm and the first publication

The workflow uses GitHub OIDC trusted publishing, not an npm token in GitHub.
Configure the package's trusted publisher for:

- GitHub owner: `kchobantonov`.
- Repository: `camunda-jsonforms-plugin`.
- Workflow filename: `release.yml`.
- Environment: `release`.

The package must exist before its trusted publisher can be configured. For the
first release, let the tagged workflow's `verify` job build and upload `workflow-npm`.
If npm publication cannot proceed before trust is configured, use an authenticated
maintainer session to publish that exact downloaded artifact:

```sh
# Replace RUN_ID with the tagged Release workflow run ID.
gh run download RUN_ID --name workflow-npm --dir release-artifacts/npm
npm login
npm publish ./release-artifacts/npm/*.tgz --access public
```

Then configure trusted publishing and rerun the failed npm job. Its integrity check
will recognize the identical published tarball. Other registry jobs may already
have completed in the first run; use the retry guidance below.

Use the GitHub-built tarball for this bootstrap. A local rebuild may have different
bytes, and the npm retry intentionally rejects a different artifact at an existing
version. Subsequent releases publish through OIDC with provenance. See
[npm trusted publishing](https://docs.npmjs.com/trusted-publishers/).

## 3. Prepare the release version and notes

Start from the intended changes merged to `master`, with normal CI passing.
Run **Prepare release version** with a stable version, for example:

```sh
gh workflow run prepare-release.yml --ref master -f version=0.0.1
```

The workflow opens `release/0.0.1` as a PR. It synchronizes all five Maven POMs and
frontend package manifests, sets the SCM tag to `v0.0.1`, updates the frontend
lockfile, and explicitly dispatches CI for that branch.

For local preparation instead, create a branch and run:

```sh
node plugin-ui/scripts/prepare-release.mjs 0.0.1
pnpm --dir plugin-ui install --lockfile-only --ignore-scripts
mvn spotless:apply
node plugin-ui/scripts/check-release.mjs 0.0.1
```

Review the version changes and commit them through a PR. Keep all runtime defaults,
Camunda compatibility changes and migrations reviewable before tagging.

Prepare a user-facing release summary covering server behavior, workflow/appearance,
Docker/runtime changes, breaking changes and migration instructions. The current
workflow creates GitHub-generated notes; Changesets has been recommended but is not
installed or wired into these release jobs yet. Until that changes, review and edit
the resulting GitHub Release body to include the prepared summary.

## 4. Verify before tagging

Use Java 17. Local frontend commands use the Node/pnpm versions pinned in the POMs
and frontend manifest. On Linux, install Playwright system libraries first if needed:

```sh
pnpm --dir plugin-ui install --frozen-lockfile
pnpm --dir plugin-ui --filter camunda-jsonforms-ui exec playwright install-deps chromium
```

Run the full verification on the prepared release checkout:

```sh
node plugin-ui/scripts/check-release.mjs 0.0.1
mvn -B clean verify
```

This verifies Java/POM formatting, imports and API Javadoc; frontend lint, formatting
and fallow; backend/core/browser tests with coverage; and the standalone workflow
consumer. Inspect [coverage/API reports](../coverage/README.md) and the generated
workflow tarball under `plugin-ui/.artifacts/`.

Optionally inspect an unsigned Central bundle without publishing:

```sh
mvn -B -s .github/central-dry-run-settings.xml -Prelease deploy
```

Those settings disable uploads, published-component lookups, signing and browser
tests. They provide the placeholder server entry required by the Central plugin.
The bundle is generated at `target/central-publishing/central-bundle.zip`; inspect
its POMs, plugin JAR, sources, Javadoc and checksums, and confirm that demo/coverage
artifacts are excluded. This command still builds and installs artifacts into the
local Maven repository. A real Central publication requires valid signatures and
credentials; the unsigned dry run does not validate either.

Review the release PR and merge it into `master` once verification passes.

## 5. Tag and run the coordinated release

Update the local branch, confirm the checkout is clean, and tag the reviewed commit:

```sh
git checkout master
git pull --ff-only
git status --short
node plugin-ui/scripts/check-release.mjs 0.0.1
git tag v0.0.1
git push origin v0.0.1
```

Pushing the tag starts [Release](../.github/workflows/release.yml). It:

1. Confirms the run is on the exact release tag and that all versions/SCM metadata agree.
2. Runs `mvn clean verify` and uploads the tested workflow tarball and quality reports.
3. Publishes to Maven Central, npm and Docker Hub in separate jobs using the same source commit.
4. Creates the GitHub Release and attaches the npm archive/checksum only after all registry jobs succeed.

The publishing jobs behave as follows:

| Job | Behavior |
| --- | --- |
| Maven | Uses `mvn -Prelease -DskipBrowserTests=true deploy`; signs and publishes the server artifacts while excluding demo/coverage |
| npm | Publishes the downloaded, verified tarball with OIDC; existing versions must have matching archive integrity |
| Docker | Builds the three versioned variants, labels them with the release/source revision, and pushes each successful image |

Docker currently uses the three root Dockerfiles and builds `linux/amd64`. The
proposed single-Dockerfile/Bake consolidation has not been implemented. Base and
history images receive runtime smoke checks before push. The Keycloak image is
built but needs a configured external realm for its runtime integration check;
see [Keycloak configuration](docker.md#keycloak-variant). It provides identity-provider
integration; a browser SSO login flow requires additional application integration.

Moving Docker aliases such as `tomcat-7.24.0` are not updated automatically.

## 6. Confirm the published release

Check all publishing jobs and the final GitHub Release. Confirm:

- Central has the plugin POM/JAR, sources, Javadoc and required parent/build POMs.
  Verify dependency resolution from a clean consumer/empty Maven local repository;
  a successful lookup against an existing local cache does not prove publication.
- npm reports the expected version and archive integrity, and the installed tarball
  registers the workflow/appearance elements using both supported entry paths.
- All three Docker tags exist, point to the intended source revision, and list the
  expected platform. Record their registry digests for reproducible deployment.
- Release notes describe compatibility and migration changes, with no claim that an
  untested Keycloak environment or additional architecture was verified.

Useful registry checks for the initial release:

```sh
npm view @chobantonov/camunda-jsonforms-svelte-shadcn-workflow-webcomponent@0.0.1 version dist.integrity
docker buildx imagetools inspect kchobantonov/camunda-bpm-platform-jsonforms:tomcat-7.24.0-jsonforms-0.0.1
docker buildx imagetools inspect kchobantonov/camunda-bpm-platform-jsonforms:tomcat-7.24.0-jsonforms-0.0.1-history
docker buildx imagetools inspect kchobantonov/camunda-bpm-platform-jsonforms:tomcat-7.24.0-jsonforms-0.0.1-history-keycloak
gh release view v0.0.1
```

To download and verify the GitHub npm asset, run from a directory without an
existing `npm-artifacts` directory:

```sh
gh release download v0.0.1 --pattern '*.tgz' --pattern SHA256SUMS --dir npm-artifacts
sha256sum -c npm-artifacts/SHA256SUMS
```

On macOS, use `shasum -a 256 -c npm-artifacts/SHA256SUMS`. The checksum entries retain
the `npm-artifacts/` prefix, so run the check from its parent directory.

If needed, update the GitHub notes from a reviewed Markdown file:

```sh
gh release edit v0.0.1 --notes-file /path/to/reviewed-release-notes.md
```

## 7. Retry a partial release

Publication across registries is not atomic. Prefer rerunning the failed jobs from
the original GitHub run so its verified npm artifact is reused. If dispatching a
new run, use the existing tag as the workflow ref:

```sh
gh workflow run release.yml --ref v0.0.1
```

A dispatch from `master` is deliberately rejected; source/provenance must correspond
to the release tag. Central skips already-published coordinates. The npm helper skips
an existing version only when its integrity matches the downloaded tarball. If it
differs, investigate the artifact/build inputs; never overwrite or unpublish a
released version to make a retry pass.

Docker retries rebuild from the same tagged source. Upstream base downloads can
change, so rebuilding may produce a new digest even when the source tag is unchanged.
Preserve the successful image digests and assess that difference before replacing
any already-published tag. The current jobs do not enforce immutable Docker tags.

If code needs a fix after any immutable package is published, prepare a new version.
Do not move the old Git tag. The GitHub Release may be absent until all jobs succeed,
even when some registry artifacts are already publicly available.

## 8. Manual publishing and recovery

Use the tagged checkout and verified artifacts when a maintainer needs to perform
a publishing job manually. These commands perform real publications.

### Maven

Configure a Maven server named `central` with the Central Portal token, and make
the signing key available to GPG. Keep the passphrase in `MAVEN_GPG_PASSPHRASE`.
A server entry can read token credentials from the environment:

```xml
<server>
  <id>central</id>
  <username>${env.CENTRAL_USERNAME}</username>
  <password>${env.CENTRAL_PASSWORD}</password>
</server>
```

Then publish from the prepared/tagged release checkout:

```sh
mvn -B -Prelease -DskipBrowserTests=true deploy
```

Do not use `central-dry-run-settings.xml` for a real publication. The release profile
rejects SNAPSHOT versions. Let Central finish publication before checking availability.

### npm

Download `workflow-npm` from the tagged verification run as shown in the bootstrap
section. Authenticate as a maintainer and publish that exact `.tgz`:

```sh
npm publish ./release-artifacts/npm/*.tgz --access public
```

Do not publish directly from a workspace package directory: its manifest still
contains build-time workspace dependencies.

### Docker

From the tagged repository root, using the release's actual versions:

```sh
RELEASE_VERSION=0.0.1
CAMUNDA_VERSION=7.24.0
RELEASE_IMAGE=kchobantonov/camunda-bpm-platform-jsonforms
RELEASE_TAG=tomcat-$CAMUNDA_VERSION-jsonforms-$RELEASE_VERSION
RELEASE_REVISION=$(git rev-parse HEAD)

docker buildx build --load --platform linux/amd64 -f Dockerfile --build-arg VERSION="$CAMUNDA_VERSION" --label "org.opencontainers.image.version=$RELEASE_VERSION" --label "org.opencontainers.image.revision=$RELEASE_REVISION" --label "org.opencontainers.image.source=https://github.com/kchobantonov/camunda-jsonforms-plugin" -t "$RELEASE_IMAGE:$RELEASE_TAG" .
docker buildx build --load --platform linux/amd64 -f Dockerfile-history --build-arg VERSION="$CAMUNDA_VERSION" --label "org.opencontainers.image.version=$RELEASE_VERSION" --label "org.opencontainers.image.revision=$RELEASE_REVISION" --label "org.opencontainers.image.source=https://github.com/kchobantonov/camunda-jsonforms-plugin" -t "$RELEASE_IMAGE:$RELEASE_TAG-history" .
docker buildx build --load --platform linux/amd64 -f Dockerfile-history-keycloak --build-arg VERSION="$CAMUNDA_VERSION" --label "org.opencontainers.image.version=$RELEASE_VERSION" --label "org.opencontainers.image.revision=$RELEASE_REVISION" --label "org.opencontainers.image.source=https://github.com/kchobantonov/camunda-jsonforms-plugin" -t "$RELEASE_IMAGE:$RELEASE_TAG-history-keycloak" .
```

Run the [Docker smoke checks](docker.md#verification). Test the
Keycloak connection with runtime configuration for the intended realm; do not bake
its URL/client credentials into the image. After validation:

```sh
docker login
docker push "$RELEASE_IMAGE:$RELEASE_TAG"
docker push "$RELEASE_IMAGE:$RELEASE_TAG-history"
docker push "$RELEASE_IMAGE:$RELEASE_TAG-history-keycloak"
```

A manual registry publication does not complete the coordinated GitHub workflow;
retry/finish the remaining jobs and confirm its final release record as well.

## 9. Begin the next development cycle

After the release is confirmed, prepare the next snapshot version:

```sh
gh workflow run prepare-release.yml --ref master -f version=0.0.2-SNAPSHOT
```

Review and merge that PR. It restores SCM tag `HEAD`, updates all Maven/frontend
versions, and leaves published `v0.0.1` artifacts unchanged.
