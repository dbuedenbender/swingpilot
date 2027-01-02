# Maven Central publishing

SwingPilot publishes four artifacts to Maven Central through the Sonatype Central Portal and the
`central-publishing-maven-plugin`:

- `io.github.dbuedenbender:swingpilot-parent:<version>` (parent POM)
- `io.github.dbuedenbender:swingpilot-agent:<version>` (Java 7 agent and library)
- `io.github.dbuedenbender:swingpilot:<version>` (MCP server and replay CLI)
- `io.github.dbuedenbender:swingpilot-maven-plugin:<version>` (Maven plugin with goal prefix `swingpilot`; new in
  0.4.0, and 0.4.0 is not yet published to Maven Central)

The demo and contract-test modules are excluded from the deployment. The release workflow
(`.github/workflows/release.yml`) deploys on a tag `v<project.version>` when the Central secrets are configured.

## 1. Verify the namespace

1. Sign in at https://central.sonatype.com/ with GitHub.
2. Add and verify the namespace `io.github.dbuedenbender`.
3. The verification uses the GitHub account `dbuedenbender`.

## 2. Create a signing key

A dedicated GPG key is used only for release signing.

```bash
gpg --quick-generate-key "dbuedenbender <dbuedenbender@users.noreply.github.com>" rsa4096 cert,sign 2y
```

Export and upload the public key:

```bash
FPR=$(gpg --with-colons --list-secret-keys --fingerprint | awk -F: '/^fpr:/ {print $10; exit}')
gpg --armor --export "$FPR" > public-key.asc
gpg --keyserver keyserver.ubuntu.com --send-keys "$FPR"
```

Export the private key for the GitHub secret:

```bash
gpg --armor --export-secret-keys "$FPR" > private-key.asc
```

Do not commit `private-key.asc` or the passphrase.

## 3. Create a Central Portal token

In the Central Portal, open the account menu and generate a user token. It consists of a username and a password.

## 4. Configure GitHub secrets

```bash
gh secret set MAVEN_CENTRAL_USERNAME --repo dbuedenbender/swingpilot
gh secret set MAVEN_CENTRAL_PASSWORD --repo dbuedenbender/swingpilot
gh secret set MAVEN_GPG_PRIVATE_KEY --repo dbuedenbender/swingpilot < private-key.asc
gh secret set MAVEN_GPG_PASSPHRASE --repo dbuedenbender/swingpilot
```

For local signing, put the same token in `~/.m2/settings.xml`:

```xml
<settings>
  <servers>
    <server>
      <id>central</id>
      <username><!-- your token username --></username>
      <password><!-- your token password --></password>
    </server>
  </servers>
</settings>
```

## 5. Trigger the release workflow

For an existing tag:

```bash
gh workflow run release.yml --repo dbuedenbender/swingpilot --ref v<version>
```

For a new version, change `project.version` on `main` from `<next>-SNAPSHOT` (currently `0.4.0-SNAPSHOT`) to the
release version, update `CHANGELOG.md`, then push a matching tag:

```bash
git tag -a v<version> -m "SwingPilot <version>"
git push origin v<version>
```

After the release, set `project.version` to the next `-SNAPSHOT` version again (see [release.md](release.md)).
The workflow refuses to publish unless it runs on the tag that matches `project.version` (`v<version>` for
`<version>`); a manual dispatch from a branch fails before anything is deployed. If the Central secrets are not
configured, the workflow still tests the build and creates the draft GitHub release, but skips the Central
deployment with a notice.

## 6. Publish in the Central Portal

`autoPublish` is `false`. After a successful workflow run:

1. Open the Central Portal.
2. Review the deployment under "Deployments".
3. Publish the release.

Maven Central versions are immutable. After publishing, the artifacts cannot be replaced; publish a new patch
version instead.

## 7. Verify the artifacts

Check that all four coordinates (the plugin from 0.4.0) are available under
`https://repo1.maven.org/maven2/io/github/dbuedenbender/` with their POM, jar, sources jar, javadoc jar,
GPG signatures and checksums. A quick consumer check:

```bash
mvn dependency:get -Dartifact=io.github.dbuedenbender:swingpilot-agent:0.3.0
mvn dependency:get -Dartifact=io.github.dbuedenbender:swingpilot:0.3.0
mvn dependency:get -Dartifact=io.github.dbuedenbender:swingpilot-maven-plugin:0.4.0
```

The plugin is new in 0.4.0 and 0.4.0 is not yet on Maven Central; the last line works once 0.4.0 is published.

The GitHub release, the Claude Desktop `.mcpb` bundle and the launcher pin (`scripts/pin-release.ps1` / `.sh`) are
separate from Maven Central; see [release.md](release.md). The Claude Code plugin downloads `swingpilot-<version>.jar`
from Maven Central and verifies its pinned SHA-256.

## Local signing test

```bash
export MAVEN_GPG_PASSPHRASE="..."
./mvnw -Prelease -DskipTests verify
```

This signs the artifacts locally and checks the release build without uploading them. To build the bundle
without uploading it, set `skipUpload` to `true` in the release profile (or pass the corresponding plugin option)
and run `./mvnw -B -Prelease,sbom deploy`; the bundle is written to `target/central-publishing/central-bundle.zip`.
