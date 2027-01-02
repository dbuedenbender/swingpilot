# Replay plans for the demo

Plans recorded with `swing_record_start` / `swing_record_stop`, replayed against `examples/swing-demo`.
The contract test runner (`contract-tests/run.ps1`, `run.sh`) replays them after the contract tests.

| Plan | What it does |
|---|---|
| `demo-save.json` | Fills the customer form, including the password field, and saves |
| `demo-orders.json` | Switches to the orders tab, selects and sorts the table, saves through the menu |
| `demo-drag.json` | Drags a source list item onto a table row and drops a file on the file drop target |

`demo-save.json` lists `password` under `secrets`. The plan stores `${password}` instead of the text that was
typed, so a replay needs the value:

```bat
set DEMO_PASSWORD=anything
java -jar swingpilot-mcp\target\swingpilot.jar --replay examples\plans\demo-save.json --port 8766 --var-env password=DEMO_PASSWORD
```

Without a value for `password` the replay stops before the first step.

`demo-drag.json` uses plan variables for the drag source, target and dropped file path. The file must exist inside
the application working directory; run the replay from the repository root:

```bat
java -jar swingpilot-mcp\target\swingpilot.jar --replay examples\plans\demo-drag.json --port 8766 --delay 0 --var source=dropTargetSource --var target=dropTableTarget --var file=examples/plans/README.md
```

| Option | Source of the value |
|---|---|
| `--var-env name=VARIABLE` | An environment variable; use this for secrets in CI |
| `--var-file name=path` | A UTF-8 file; one line end at its end is ignored |
| `--var name=value` | The command line; other processes can see it, so do not use it for secrets |
| `--report path.xml` | JUnit XML report for the steps |
| `--screenshot-on-failure --screenshot-dir dir` | Save a PNG of the app for each failed step under `dir` |

In a Maven build, `swingpilot:replay` starts the application, replays the configured plans, writes the JUnit
reports and failure screenshots, stops the application and fails `mvn verify` on a failed plan. See
[Maven plugin](../../docs/maven-plugin.md#replay-goal).

Values that the endpoint repeats in an error message appear as `${name}` in the console output and the JUnit report.
Ordinary values shorter than four characters are not masked.
