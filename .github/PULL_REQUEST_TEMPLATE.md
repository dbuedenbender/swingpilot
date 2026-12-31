## What does this change?

<!-- One or two sentences. Link the issue if there is one. -->

## Checks

- [ ] `./mvnw -B clean install` passes (JDK 11–19, window tests with a display).
- [ ] No new Java 8+ APIs in `swingpilot-agent` or the demo (`--release 7`).
- [ ] New endpoint/operation: added to `Operations` and the direct-route aliases.
- [ ] New tool: added to `ToolCatalog`, profile, `docs/tools.md` and `swing_exec` description if it is an operation.
- [ ] `CHANGELOG.md` updated for user-visible changes.
- [ ] No tokens, passwords or customer data in logs, tests or screenshots.
