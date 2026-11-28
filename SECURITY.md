# Security

## Threat model

The agent endpoint runs inside the Swing application and can read and drive its UI. Whoever reaches the
endpoint can do what a user at the keyboard can do. It therefore:

- binds to 127.0.0.1 only;
- accepts only requests whose `Host` header names the loopback address and that carry no `Origin` header,
  so a web page cannot reach it through DNS rebinding;
- requires the `X-SwingPilot-Token` header when a token is set (`token=auto` writes a random one to a
  per-user file that is deleted when the JVM exits);
- without a token, accepts POST requests only with the `X-SwingPilot-Client` header;
- rejects request bodies over 1 MiB and handles at most 8 requests in parallel;
- with `swingpilot.readonly=true`, rejects every POST;
- with `swingpilot.deny`, refuses to drive the listed components, also through menus, keys and the robot;
- with `swingpilot.dangerous=false`, refuses to close windows;
- never returns the content of password fields and keeps it out of recorded plans.

Profiles (`SWINGPILOT_TOOLS=core|standard|all`) only decide which tools `tools/list` shows. They are **not** a
security boundary: `swing_exec` reaches operations outside the active profile. Use `swingpilot.readonly`,
`swingpilot.deny` and `swingpilot.dangerous` for restrictions.

Read-only mode rejects POSTs, but read operations can still have side effects in the application (for example
`tableRows` scrolls a lazy table and may load rows from a database). Use a test instance when that matters.

Use a token whenever other users or processes on the machine are not trusted.

## Residual risk: Java 7

Target applications on Java 7 get no security updates from Oracle or most OpenJDK vendors. SwingPilot opens
a local network endpoint in such a JVM. Run it only where the agent is meant
to drive the application, and do not leave it enabled in production.

## FxPilot

SwingPilot is derived from FxPilot 1.1.1. Security fixes are not shared automatically. Each project checks
the other's fixes and ports them on purpose. Report a problem that affects both projects to both.

## Reporting

Report vulnerabilities privately to the maintainer (dbuedenbender) rather than in a public issue. Use GitHub's
private vulnerability reporting: https://github.com/dbuedenbender/swingpilot/security/advisories/new
