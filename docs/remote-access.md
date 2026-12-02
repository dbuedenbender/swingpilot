# Remote access over SSH

SwingPilot's endpoint stays on `127.0.0.1`. To drive an application on another machine, run the MCP server on
that machine and carry its stdio protocol over SSH:

```text
MCP client (Claude Code, Claude Desktop, IDE ...)
   |  ssh, stdio
   v
swingpilot.jar            MCP server on the application host, Java 11+
   |  HTTP on 127.0.0.1 + token
   v
swingpilot-agent.jar      inside the Swing application, Java 7+
```

SSH provides encryption, server authentication and user authentication. The endpoint is not exposed on the
network and needs no HTTPS. This is not a new MCP transport: MCP stdio remains the transport, and SSH is the
pipe that carries it.

Do not solve remote access by binding the endpoint to `0.0.0.0` or by publishing its port. The agent was
designed for loopback and its Host/Origin checks assume that.

## Requirements

- OpenSSH client on the machine that runs the MCP client.
- Java 11 or newer on the application host. Do not rely on `java` from `PATH` when the same machine also runs a
  Java 7 application; point the wrapper at the JDK 11 executable.
- `swingpilot.jar` and the wrapper scripts on the application host, for example from the release package in
  `/opt/swingpilot`.

## Run the MCP server on the application host

The wrappers set a working directory and safe defaults and then start the existing stdio server:

| Script | Platform |
|---|---|
| `scripts/swingpilot-mcp-ssh.sh` | Linux, macOS, Git Bash, WSL |
| `scripts/swingpilot-mcp-ssh.cmd` | Windows |

They use these variables:

| Variable | Default | Meaning |
|---|---|---|
| `SWINGPILOT_JAVA` | `java` | Java 11+ executable. Use an absolute path when `java` is Java 7. |
| `SWINGPILOT_JAR` | next to the wrapper or the launcher cache | The MCP server jar. If it is missing, the wrapper falls back to `swingpilot-mcp.sh`/`.cmd`, which downloads the pinned release. |
| `SWINGPILOT_WORKDIR` | `~/.swingpilot` | Working directory for plans, baselines and reports; relative tool paths resolve here. |
| `SWINGPILOT_URL` | `http://127.0.0.1:8766` | Endpoint of the application on the application host. |
| `SWINGPILOT_TOOLS` | `standard` | Tool profile (`core`, `standard` or `all`). |
| `SWINGPILOT_EXEC` | `false` | Enables the raw `swing_exec` tool. |
| `SWINGPILOT_DANGEROUS` | `false` | The remote wrapper disables closing windows and confines file tools to the working directory unless this is explicitly set. |
| `SWINGPILOT_TOKEN` | unset | Static token when the application does not use `token=auto` (the default). |
| `SWINGPILOT_TOKEN_DIR` | per-user default | Directory of the token file when the application uses a custom `token=auto` directory. |

A minimal wrapper invocation looks like this:

```sh
ssh -T appuser@apphost /opt/swingpilot/scripts/swingpilot-mcp-ssh.sh
```

Set `SWINGPILOT_JAVA` in the wrapper or in the remote environment if `java` is not Java 11+:

```sh
export SWINGPILOT_JAVA=/opt/jdk-11/bin/java
export SWINGPILOT_JAR=/opt/swingpilot/swingpilot.jar
exec /opt/swingpilot/scripts/swingpilot-mcp-ssh.sh
```

Keep the wrapper silent. Any line a shell profile, MOTD or wrapper writes to stdout corrupts the JSON-RPC
stream. Send diagnostics to stderr only.

## SSH configuration

Use key authentication and verify the host key. A prompt on the terminal is fine during setup, but the MCP
client starts `ssh` as a child process without a terminal: an unknown host key or a password prompt makes the
server hang.

`~/.ssh/config`:

```sshconfig
Host swingpilot-app
    HostName apphost.example.com
    User swingpilot
    IdentityFile ~/.ssh/swingpilot_ed25519
    IdentitiesOnly yes
    BatchMode yes
    RequestTTY no
    ServerAliveInterval 30
    ServerAliveCountMax 3
    StrictHostKeyChecking yes
```

- `RequestTTY no` is the same as `-T`; no PTY means no echo and no line-ending translation.
- `BatchMode yes` prevents password and passphrase prompts from reaching the protocol stream.
- `ServerAliveInterval` keeps long `swing_wait_for` calls and replays alive through NAT and firewalls.
- Add the host key to `known_hosts` after checking its fingerprint out of band, for example with
  `ssh-keyscan -t ed25519 apphost.example.com`.

### Restrict the key to the MCP server

If the key is only meant to start SwingPilot, use a forced command in `~/.ssh/authorized_keys`:

```text
command="/opt/swingpilot/scripts/swingpilot-mcp-ssh.sh",no-agent-forwarding,no-port-forwarding,no-pty,no-X11-forwarding ssh-ed25519 AAAA... swingpilot-mcp
```

The key can then start nothing but the MCP server. Use a separate key when you also need `scp` or an
interactive shell.

## MCP client configuration

### Claude Code

```bat
scripts\install-claude-code-ssh.ps1 -SshHost swingpilot-app
```

or, without the installer:

```sh
claude mcp add --scope user swingpilot -- \
  ssh -T -o BatchMode=yes swingpilot-app /opt/swingpilot/scripts/swingpilot-mcp-ssh.sh
```

With a forced command the remote command can be omitted:

```sh
claude mcp add --scope user swingpilot -- ssh -T swingpilot-app
```

### Claude Desktop

```bat
scripts\install-claude-desktop-ssh.ps1 -SshHost swingpilot-app
```

The installer writes an entry like this to `claude_desktop_config.json`:

```json
{
  "mcpServers": {
    "swingpilot": {
      "command": "ssh",
      "args": [
        "-T",
        "-o", "BatchMode=yes",
        "swingpilot-app",
        "/opt/swingpilot/scripts/swingpilot-mcp-ssh.sh"
      ]
    }
  }
}
```

On Windows the SSH executable is often `C:\Windows\System32\OpenSSH\ssh.exe`; pass it with `-Ssh`. For a
Windows application host, use the `.cmd` wrapper as the remote command:

```bat
scripts\install-claude-code-ssh.ps1 -SshHost appuser@apphost -RemoteWrapper "C:\SwingPilot\scripts\swingpilot-mcp-ssh.cmd"
scripts\install-claude-desktop-ssh.ps1 -SshHost appuser@apphost -RemoteWrapper "C:\SwingPilot\scripts\swingpilot-mcp-ssh.cmd"
```

## Token

The endpoint token remains part of authentication; SSH does not replace it.

- **Application and MCP server run as the same OS user:** leave the token unset or use `token=auto`. The MCP
  server reads the per-user token file and picks up a new token when the application restarts.
- **Different OS users:** use a static token on both sides, or a shared `swingpilot.tokenDir`. The token file is
  created readable by the current user only (POSIX permissions or a Windows ACL), so group access needs an
  explicit ACL change; a static token is usually simpler.
- **`token=none`:** the endpoint accepts POSTs with only the `X-SwingPilot-Client` header. Do not use that mode
  for remote access.

Keep the token out of the SSH command line: process lists, shell history and logs may record it. Put it in the
remote wrapper, a file with owner-only permissions, or the remote user's service environment. `SWINGPILOT_TOKEN`
in the MCP process environment is read by the server when `SWINGPILOT_URL` names the same endpoint.

## Files and paths

When the MCP server runs on the application host, these are written and read **there**:

- recorded plans (`swing_record_stop file=...`)
- replayed plans and JUnit reports
- screenshot baselines and diff images
- failure screenshots

The default working directory is `~/.swingpilot`; absolute paths stay absolute, and `SWINGPILOT_DANGEROUS=false`
confines relative and absolute file operations to that directory. Create the directory and make it writable for
the SSH user. Use `scp`/`rsync` or a shared mount to move plans between machines.

If the files must stay on the client, use the port-forwarding variant below.

## Alternative: local MCP server with port forwarding

Run the MCP server locally and forward the loopback endpoint through SSH:

```sh
ssh -N -L 127.0.0.1:8766:127.0.0.1:8766 appuser@apphost
```

Then the local MCP server uses:

```text
SWINGPILOT_URL=http://127.0.0.1:8766
SWINGPILOT_TOKEN=<static token>
```

The endpoint still sees `Host: 127.0.0.1:8766` and accepts the request. The local MCP server cannot read the
remote `token=auto` file, so this variant needs a static token or a copied token file. Its advantage is that
plans, baselines and reports stay on the client machine.

Do not forward the port to `0.0.0.0`; binding the local side to `127.0.0.1` is enough.

## Security checklist

- Keep the endpoint on loopback. Never publish its port or bind it to a network interface.
- Use SSH key authentication and verify the host key before the first MCP start.
- Run `ssh` with `-T`/`RequestTTY no` and `BatchMode yes`.
- Do not merge stderr into stdout (`2>&1`); stdout belongs to JSON-RPC.
- Restrict the key with a forced command and `no-agent-forwarding,no-port-forwarding,no-pty`.
- Run the MCP server and the application as the same least-privileged user, or use a static token.
- Keep the wrapper's default `SWINGPILOT_DANGEROUS=false` unless the workflow needs closing windows or files
  outside the working directory.
- Set `swingpilot.auditFile` on the application host when you need a record of remote write actions; the log
  stays on that host.
- Treat SSH access as equivalent to sitting at the application's keyboard. Restrict who can use the key.
- Java 7 is end-of-life; SSH protects the transport, not the target JVM.

## Smoke test

The repository includes a small check for the stdio path. It does not need the application to be running; a
successful ping only proves that SSH and the MCP server work:

```sh
scripts/ssh-smoke.sh appuser@apphost /opt/swingpilot/scripts/swingpilot-mcp-ssh.sh
```

Expected:

```text
[swingpilot] MCP stdio ping OK via appuser@apphost
```

After the ping, call `swing_health` from the agent to test the endpoint and the token.

## Troubleshooting

### The client reports a JSON parse error or closes immediately

Something wrote to stdout. Check the remote shell profile, MOTD, wrapper and SSH invocation. Use `ssh -T`, keep
all diagnostics on stderr, and never use `2>&1`.

### `UnsupportedClassVersionError`

`SWINGPILOT_JAVA` points at Java 7. Use an absolute path to a Java 11+ executable, for example
`/opt/jdk-11/bin/java` or `C:\Program Files\Eclipse Adoptium\jdk-11\bin\java.exe`.

### `401 UNAUTHORIZED`

The MCP server cannot read the application's token file. Run both as the same user, set `SWINGPILOT_TOKEN_DIR`
to the application's token directory, or configure the same static token on both sides.

### `403 HOST_REJECTED`

The request reached the endpoint with a non-loopback `Host` header. With SSH stdio this should not happen; with
a reverse proxy, rewrite `Host` to `127.0.0.1:<port>` or keep the endpoint behind an SSH tunnel.

### The first connection hangs

An unknown host key or a password/passphrase prompt is waiting. Add the host key to `known_hosts`, use
`BatchMode yes`, and load the key into `ssh-agent` if it is encrypted.

### Long waits or replays fail

Raise the MCP client's tool timeout and set `ServerAliveInterval` in the SSH configuration. `swing_wait_for`
allows up to 120 seconds; a replay can take longer.

## Limits

- The MCP server is stdio-only. There is no MCP HTTP/SSE transport and no OAuth support.
- The agent has no HTTPS server and no remote bind. That is intentional.
- SSH carries the protocol but does not add per-token scopes, per-client audit or rate limits. Use OS users,
  SSH restrictions, the deny list and read-only mode for the same protections as local operation.