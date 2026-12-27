# Launcher, installer and build scripts

Java cannot start a jar from an HTTP URL: `-jar` and `-javaagent` need a local file. The launchers and installers
download the MCP server `swingpilot.jar` from its GitHub release into a local cache, verify its SHA-256 and start or
register it. They do not download `swingpilot-agent.jar`, the agent for the Swing application; take that file from the
[release](https://github.com/dbuedenbender/swingpilot/releases).

## Install for Claude on Windows

```bat
scripts\install-claude-code.cmd -Java C:\path\to\jdk-11\bin\java.exe
scripts\install-claude-desktop.cmd -Java C:\path\to\jdk-11\bin\java.exe
```

| Option | Default | Meaning |
|---|---|---|
| `-Java` | `java` | Java that runs the MCP server. The installers check that it is Java 11 or newer. |
| `-Jar` | | Registers a local `swingpilot.jar`, for example your own build; nothing is downloaded. |
| `-Url` | `http://127.0.0.1:8766` | Endpoint of the application |
| `-Token` | | Static token; not needed with `token=auto`, the default of the agent |
| `-Version` | pinned version | Another published version |
| `-Sha256` | | Expected checksum for `-Version` |
| `-ConfigPath` | `%APPDATA%\Claude\claude_desktop_config.json` | Claude Desktop only: the configuration file |

The Claude Code installer replaces an existing user-scope entry `swingpilot`. The Claude Desktop installer copies the
configuration to `.bak` and changes only the `swingpilot` entry. Restart Claude Desktop afterwards.

## Application on another machine

| Script | Runs on | Purpose |
|---|---|---|
| `swingpilot-mcp-ssh.sh` / `.cmd` | application host | Starts the MCP server with a working directory, `SWINGPILOT_EXEC=false` and `SWINGPILOT_DANGEROUS=false` |
| `install-claude-code-ssh.ps1` / `.cmd` | client | Registers `ssh ... swingpilot-mcp-ssh` with Claude Code |
| `install-claude-desktop-ssh.ps1` / `.cmd` | client | Adds the same entry to `claude_desktop_config.json` |
| `ssh-smoke.sh` | client | Sends an MCP ping over SSH and checks the reply |

SSH keys, forced commands, tokens and file paths are covered in [Remote access](../docs/remote-access.md).

## Launcher without an installer

`swingpilot-mcp.cmd` (Windows) and `swingpilot-mcp.sh` (Linux, macOS) download the jar on the first start and then run
it. Use the launcher as the command of any MCP client:

```json
{
  "mcpServers": {
    "swingpilot": {
      "command": "cmd",
      "args": ["/c", "C:\\path\\to\\swingpilot-mcp.cmd"],
      "env": {
        "SWINGPILOT_URL": "http://127.0.0.1:8766",
        "SWINGPILOT_JAVA": "C:\\path\\to\\jdk-11\\bin\\java.exe"
      }
    }
  }
}
```

On Linux and macOS, use the absolute path of `swingpilot-mcp.sh` as `command`, without `args`.

| Variable | Meaning |
|---|---|
| `SWINGPILOT_JAVA` | Java 11+ executable; default `java` |
| `SWINGPILOT_VERSION` | Published version to run instead of the pinned one |
| `SWINGPILOT_SHA256` | Expected SHA-256 of the download |

The cache is `%LOCALAPPDATA%\SwingPilot` on Windows and `${XDG_CACHE_HOME:-$HOME/.cache}/swingpilot` elsewhere. The file
name contains the version.

## Version and checksum

The pinned version and its SHA-256 are at the top of each launcher. Every download is checked before it goes into the
cache, and a failed download is deleted.

- The pinned version is checked against the hash in the script, so a jar changed on the server is rejected.
- Another version is checked against `SWINGPILOT_SHA256` (installers: `-Sha256`). Without it, the `.sha256` file of
  the same release is used. That file comes from the same server as the jar, so it only detects a broken download.

The scripts do not check a jar again that is already in the cache.

## For maintainers

| Script | Purpose |
|---|---|
| `build-release.sh` / `.ps1` | Builds `dist/swingpilot-<version>.zip` from the packaged jars |
| `build-mcpb.sh` / `.ps1` | Builds the Claude Desktop bundle `swingpilot-<version>.mcpb` from `mcpb/` and `swingpilot.jar`; needs the `jar` tool of a JDK 11 or newer |
| `pin-release.sh` / `.ps1` | Writes the version and SHA-256 of a published release into the launchers, the Claude Code plugin and the docs |

Run `pin-release` after the GitHub release is published, not while it is a draft. The steps are in
[Release](../docs/release.md).
