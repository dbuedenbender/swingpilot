# Versioning and compatibility

SwingPilot follows semantic versioning. Before 1.0, minor versions may contain breaking changes; patch versions
should not.

## Development versions

`main` carries the next `-SNAPSHOT` version (currently `0.4.0-SNAPSHOT`), so a build from `main` can be told apart
from a release. A release commit on `main` uses the release version without `-SNAPSHOT` and is tagged
`v<version>`; after every release, `main` is set to the next `-SNAPSHOT` version. Documentation names the latest
released artifact versions and marks features that need the unreleased next version with *from <version>* (for
example *from 0.4.0*).

## Public API

- The agent's public Java API is `SwingPilotAgent`, `SwingPilotServer` and the documented configuration
  properties. `io.github.dbuedenbender.swingpilot.internal.*` is not API and may change in any release.
- The MCP tool names, profiles and the HTTP API are public contracts.
- The MCP server's own classes are an application, not a library; they are package-private.

## HTTP API

- The current API is version 1; `/health` reports `apiVersion`.
- New endpoints, operations, optional parameters, fields and error details are additive and may appear in a
  minor release.
- Removing/renaming an endpoint, operation, parameter or error code is a breaking change and requires a major
  release (or a deprecation in a minor release first).
- Direct action endpoints and `/exec` operations are aliases; they must stay behaviourally identical.

## MCP

- Supported protocol versions are listed in `SwingPilotMcpServer.SUPPORTED_PROTOCOLS`.
- Tool schemas may gain optional properties in a minor release; required properties and tool names are stable.
- `SWINGPILOT_TOOLS` profiles decide discoverability only, not security. `swing_exec` is disabled by default;
  `SWINGPILOT_EXEC=true` enables it, and it then intentionally reaches all endpoint operations.

## Plans

- Recorded plans carry `planVersion`. The current version is 1.
- Replay accepts the current version and plans without the field (treated as 1).
- Unknown versions fail before the first step.
- New optional step fields are additive; changing the meaning of a step or a variable is breaking.

## Deprecation

Deprecations are announced in `CHANGELOG.md` and, where possible, in tool descriptions. Removals happen no
earlier than the next minor release, and never in a patch release.
