# Compatibility

Tested and expected environments. “Tested” means covered by CI or the contract runner; other combinations are
supported but not continuously verified.

## Java

| Component | Java | Notes |
|---|---|---|
| Agent / demo | 7+ | Compiled with `--release 7`; CI uses a Java 7 runtime for the contract job |
| MCP server | 11+ | Uses `java.net.http` and `java.nio.file` |
| Build | 11–19 | Enforced by `maven-enforcer-plugin`; JDK 20+ cannot compile for 7. With `-Pjdk11-toolchain` Maven may run on 20+ while the compiler uses a JDK 11 toolchain; see [Build with a JDK 11 toolchain](build-toolchain.md) |

## Operating systems

- Windows (desktop session for the window tests).
- Linux with a display or `xvfb-run` for the window tests.
- macOS is expected to work; the window tests need a desktop session.

## Look and feel / DPI

- The test fixtures use the system look and feel; the CI matrix runs the window tests with Metal and Nimbus
  (`-Dtest.laf=...`).
- High-DPI is supported for painting and screenshots; robot coordinates are screen coordinates and should be
  verified per environment.
- Custom painted components are visible through screenshots; their internal state is not readable unless they
  expose it through accessible names or component names.

## Known limits

See [CHANGELOG.md](../CHANGELOG.md#known-limitations). The most important ones:

- `ref` paths are positional. Use `uid` when popups/dialogs can change the path.
- `swing_click_menu` needs the menu bar on the root pane.
- Cell editors made of a panel with a lookup button are not supported by table edit.
- Text fields that commit on Enter/focus loss need an explicit Enter.
- Icons are visible in screenshots, not as text.
