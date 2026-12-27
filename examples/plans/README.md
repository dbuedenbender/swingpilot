# Replay plans for the demo

Plans recorded with `swing_record_start` / `swing_record_stop`, replayed against `examples/swing-demo`.
The contract test runner (`contract-tests/run.ps1`, `run.sh`) replays them after the contract tests.

| Plan | What it does |
|---|---|
| `demo-save.json` | Fills the customer form, including the password field, and saves |
| `demo-orders.json` | Switches to the orders tab, selects and sorts the table, saves through the menu |

`demo-save.json` lists `password` under `secrets`. The plan stores `${password}` instead of the text that was
typed, so a replay needs the value:

```bat
java -jar swingpilot-mcp\target\swingpilot.jar --replay examples\plans\demo-save.json --port 8766 --var password=anything
```

Without `--var password=...` the replay stops before the first step. All options and the plan format are in
[Record and replay](https://github.com/dbuedenbender/swingpilot/blob/main/docs/record-replay.md).
