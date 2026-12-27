# Release

SwingPilot currently publishes GitHub releases; Maven Central is not configured. The release workflow is
`.github/workflows/release.yml` and is triggered by a tag `v<project.version>`.

## Before tagging

- [ ] `CHANGELOG.md` has the release notes and no `Unreleased` leftovers.
- [ ] `README.md` says the right version/status.
- [ ] `pom.xml` `<version>` is the release version (no `SNAPSHOT`).
- [ ] `./mvnw -B clean install` passes with JDK 11 and all window tests.
- [ ] `./mvnw -B -Psbom verify` passes and writes `target/bom.json`.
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

The script also packs the Claude Desktop bundle and needs the `jar` tool of a JDK 11 or newer for it (`JAVA_HOME` or
`PATH`).

This writes `dist/<version>/` and `dist/swingpilot-<version>.zip` with:

- `swingpilot-agent.jar`, `swingpilot.jar`, `swing-demo.jar`
- `swingpilot-<version>.mcpb`, the bundle for Claude Desktop
- `README.md`, `CHANGELOG.md`, `LICENSE`, `NOTICE`, `SECURITY.md`, `CONTRIBUTING.md`, `SUPPORT.md`,
  `CODE_OF_CONDUCT.md`, `SKILL.md`, `llms.txt`
- `docs/`, `plans/`, `scripts/`
- `swingpilot-sbom.json`, `SHA256SUMS`

## Publish

```bat
git tag -a v0.2.0 -m "SwingPilot 0.2.0"
git push origin main
git push origin v0.2.0
```

The workflow builds, tests, signs the jars, the bundle and the SBOM with cosign, attests provenance and creates a
**draft** GitHub release. It stops if the release of this tag is already published. Check the draft:

- [ ] All assets and `.bundle` files are attached.
- [ ] `SHA256SUMS` matches the downloaded files.
- [ ] `cosign verify-blob --bundle <file>.bundle <file>` succeeds.
- [ ] The release body matches `CHANGELOG.md`.
- [ ] The demo starts from the package and `swing_health` answers.

Then publish the draft and run the installer pin:

```bat
powershell -File scripts\pin-release.ps1 0.2.0
```

It writes the version and the SHA-256 into the launchers, the Claude Code plugin and the documentation. Then check the
notes in `README.md` and `docs/` that call features new or unreleased, and commit the change.

After publishing, update `README.md` and `CHANGELOG.md` for the next development version.

## Maven Central (optional, not set up)

Maven Central additionally needs `url`, `scm`, `distributionManagement`, a verified Sonatype namespace, GPG
keys/secrets and a deploy job. The existing source/javadoc jars and the `release` GPG profile are the starting
point. Do not mix this with the GitHub release until the coordinates and signing secrets are stable.

## If something is wrong

Delete the draft release and the tag, fix the commit, and repeat. Do not move a published tag; publish a new
patch version instead.
