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

- Windows: tested. CI runs the unit tests without a display; the window tests need a desktop session and run
  locally.
- Linux: tested. CI runs the window tests with `xvfb-run` and the contract tests on Java 7.
- macOS: not tested; no CI job or contract run covers it. Reports are welcome.

## Look and feel / DPI

- The test fixtures use the system look and feel; the CI matrix runs the window tests with Metal and Nimbus
  (`-Dtest.laf=...`).
- High-DPI is supported for painting and screenshots; robot coordinates are screen coordinates and should be
  verified per environment.
- Custom painted components are visible through screenshots; their internal state is not readable unless they
  expose it through accessible names or component names.

## Known limits

Current as of 0.3.0 and the unreleased changes after it.

- `ref` paths are positional. Use `uid` when popups or dialogs can change the path.
- Clicks report `done` without checking what they caused. After a click that should close a dialog, check with
  `swing_list_windows` or `swing_assert`; `swing_window` reports `stillOpen` itself.
- Dialogs opened later through `invokeLater` are reported only with `settleMs` on the action.
- Custom painted components are readable only through component or accessible names, otherwise in screenshots.
- Robot coordinates can be off on high-DPI setups.
- Drag and drop of data between components works only with the real mouse (`swing_robot_drag`).
- Modal internal frames are not recognised as modal dialogs.
- The checks of the deny list were tested on Windows with JDK 17 and the default look and feel.
- Recording user input has its own list: [What is not recorded](record-replay.md#what-is-not-recorded).
- macOS is not tested.
