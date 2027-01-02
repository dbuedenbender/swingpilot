# Release

SwingPilot publishes GitHub releases and Maven Central from the same release workflow. The workflow is
`.github/workflows/release.yml` and is triggered by a tag `v<project.version>`. Maven Central setup and secrets
are described in [maven-central.md](maven-central.md).

`main` always carries the next development version as `-SNAPSHOT` (currently `0.4.0-SNAPSHOT`). A release commit
on `main` changes `project.version` to the release version (no `-SNAPSHOT`) and is tagged; after the release,
`main` is set to the next `-SNAPSHOT` version again (for example `0.4.0-SNAPSHOT` after `0.3.0`).

## Before tagging

- [ ] `CHANGELOG.md` has the release notes and no `Unreleased` leftovers.
- [ ] `README.md` says the right version/status.
- [ ] `pom.xml` `<version>` is the release version (no `SNAPSHOT`), with the same version in every module POM.
- [ ] GitHub secrets for Maven Central are configured (see [maven-central.md](maven-central.md)).
- [ ] `./mvnw -B clean install` passes with JDK 11 and all window tests.
- [ ] `./mvnw -B -Psbom verify` passes and writes `target/bom.json`.
- [ ] `./mvnw -B -Prelease -DskipTests verify` signs the artifacts locally (requires the GPG key/passphrase).
- [ ] `powershell -File contract-tests/run.ps1 -Java7Home <jdk7>` or `JAVA7_HOME=<jdk7> bash contract-tests/run.sh`
      passes.
- [ ] `./mvnw -Pheadless verify` passes.
- [ ] The working tree is clean; the intended commit is on `main`.

## Build the package locally

```bat
mvnw.cmd -B -Psbom -DskipTests package
powershell -File scripts\build-release.ps1
```

```sh
./mvnw -B -Psbom -DskipTests package
bash scripts/build-release.sh
```

This writes `dist/<version>/` and `dist/swingpilot-<version>.zip` with:

- `swingpilot-agent.jar`, `swingpilot.jar`, `swingpilot-maven-plugin-<version>.jar`, `swing-demo.jar`
- `README.md`, `CHANGELOG.md`, `LICENSE`, `NOTICE`
- `docs/`, `plans/`, `scripts/`
- `swingpilot-sbom.json`, `SHA256SUMS`

The release workflow additionally builds and attaches `swingpilot-<version>.mcpb` for Claude Desktop.

## Publish

```bat
git tag -a v0.3.0 -m "SwingPilot 0.3.0"
git push origin main
git push origin v0.3.0
```

The workflow builds, tests, deploys to the Sonatype Central Portal (when the Central secrets are configured),
signs the jars (including `swingpilot-maven-plugin-<version>.jar` in the release package) and SBOM with cosign,
attests provenance and creates a **draft** GitHub release. The Central
deployment uses `autoPublish=false`, so it is validated but not published until you approve it in the Portal.

Check the draft:

- [ ] All assets and `.bundle` files are attached.
- [ ] `SHA256SUMS` matches the downloaded files.
- [ ] `cosign verify-blob --bundle <file>.bundle <file>` succeeds.
- [ ] The release body matches `CHANGELOG.md`.
- [ ] The demo starts from the package and `swing_health` answers.

Check the Maven Central deployment:

- [ ] The deployment appears in the Central Portal under "Deployments" and validation succeeded.
- [ ] The bundle contains only the parent POM, `swingpilot-agent`, `swingpilot` and `swingpilot-maven-plugin`
      (no demo or contract tests).
- [ ] All four coordinates have POM, jar, sources jar, javadoc jar, `.asc` signatures and checksums.
- [ ] Publish the deployment in the Central Portal.
- [ ] The release contains `swingpilot-<version>.mcpb`; the `mcp-registry` workflow publishes `server.json` after
      the GitHub release is published (or run it with `workflow_dispatch`).

Then publish the GitHub draft and run the installer pin:

```bat
powershell -File scripts\pin-release.ps1 0.3.0
```

After publishing, set `project.version` in `pom.xml` and every module POM to the next `-SNAPSHOT` version (for
example `0.4.0-SNAPSHOT` after `0.3.0`), update the version numbers in the docs/README that name the latest
released artifacts and update `CHANGELOG.md` for the next development version. `main` must report a `-SNAPSHOT`
version except in the release commit that is tagged.

## If something is wrong

If Central validation fails or the deployment has not been published yet, discard the deployment in the
Central Portal before publishing. Delete the draft GitHub release and the tag, fix the commit, and repeat. Do
not move a published tag or reuse a published Maven Central version; publish a new patch version instead.
