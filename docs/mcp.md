# MCP server

AndroidVPS can expose a small [Model Context Protocol](https://modelcontextprotocol.io)
server, so an AI client can inspect and manage the phone's Debian stack. It is optional and
off by default.

The server runs inside the AndroidVPS process. Keep the app alive (the foreground server
service is the reliable way) when you want MCP reachable in the background.

## Quick start: AI agent on a laptop

This is the common setup: the app is on the phone, the AI client is on a laptop, and both are
on the same Wi-Fi.

1. **Prepare the phone.** Open AndroidVPS, install Debian, install the stack, then tap
   **Start server** on the Home tab.
2. **Enable MCP.** Go to **Settings → MCP server** and turn on **MCP server**.
3. **Allow the LAN.** Turn on **Allow LAN access**. Without this, MCP only listens on
   `127.0.0.1` inside the phone.
4. **Read the endpoint.** The row under the toggle shows something like
   `http://192.168.1.10:8790/mcp`. That IP is the phone's Wi-Fi address. You can also find it
   in **Settings → Server → Local address** (it looks like `http://192.168.1.10:8080`).
5. **Copy the token.** Tap **Copy token**. Every request needs it in an `Authorization`
   header.
6. **Point the client at it.** Use `http://<phone-ip>:8790/mcp` and the bearer token. See
   [Client setup](#client-setup) for exact examples.

Sanity check from the laptop before configuring the agent:

```sh
curl -s http://192.168.1.10:8790/mcp \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'
```

A successful call returns `{"jsonrpc":"2.0","result":{"tools":[...]}}`. If you open the URL
in a browser you get `405 Method Not Allowed`; that is expected, because MCP only accepts
`POST`.

If the laptop cannot reach the phone, check that both are on the same subnet and that the
router does not isolate wireless clients. Guest Wi-Fi usually blocks this.

## Transport

- Endpoint: `POST http://<host>:8790/mcp` — JSON-RPC 2.0 over HTTP.
- The response is a JSON body; server-initiated SSE is not offered, so `GET` returns 405.
- Authentication is required on every request:

```http
Authorization: Bearer <token>
```

- Loopback only by default. Turn on **Allow LAN access** to bind all interfaces.
- A `Mcp-Session-Id` is not issued; the server is stateless.

## Client setup

Copy the token from **Settings → MCP server → Copy token**. Use the endpoint shown on that
screen, replacing `127.0.0.1` when the client runs on another device.

### Claude Code

```sh
claude mcp add --transport http androidvps http://192.168.1.10:8790/mcp \
  --header "Authorization: Bearer <token>"
```

Check it with `claude mcp list`. Remove it later with
`claude mcp remove androidvps`.

### Cursor

Use a project `.cursor/mcp.json` or the global `~/.cursor/mcp.json`:

```json
{
  "mcpServers": {
    "androidvps": {
      "url": "http://192.168.1.10:8790/mcp",
      "headers": {
        "Authorization": "Bearer <token>"
      }
    }
  }
}
```

### VS Code / GitHub Copilot

Use `.vscode/mcp.json` in the workspace, or the user-level MCP configuration:

```json
{
  "servers": {
    "androidvps": {
      "type": "http",
      "url": "http://192.168.1.10:8790/mcp",
      "headers": {
        "Authorization": "Bearer <token>"
      }
    }
  }
}
```

### Generic streamable-HTTP client

```json
{
  "mcpServers": {
    "androidvps": {
      "type": "http",
      "url": "http://192.168.1.10:8790/mcp",
      "headers": {
        "Authorization": "Bearer <token>"
      }
    }
  }
}
```

### Clients that only support stdio

Bridge the HTTP endpoint with [`mcp-remote`](https://www.npmjs.com/package/mcp-remote).
This needs Node.js on the laptop.

```json
{
  "mcpServers": {
    "androidvps": {
      "command": "npx",
      "args": [
        "-y",
        "mcp-remote",
        "http://192.168.1.10:8790/mcp",
        "--header",
        "Authorization: Bearer <token>"
      ]
    }
  }
}
```

### Keep it loopback and use ADB

If you do not want to enable LAN access, forward the port over ADB from the laptop:

```sh
adb forward tcp:8790 tcp:8790
```

Then point the client at `http://127.0.0.1:8790/mcp`. The forward lasts until ADB is
restarted, the phone reboots, or you run `adb forward --remove tcp:8790`.

## Tools

| Tool | Access | Purpose |
| --- | --- | --- |
| `get_server_status` | read | Debian phase, server state, services, counts, MCP config |
| `list_services` | read | Supervised services with status and ports |
| `list_projects` | read | Runtime, version, mode, port, storage, status, paths |
| `project_logs` | read | Recent project or nginx log lines |
| `list_schedules` | read | Cron-backed jobs |
| `schedule_logs` | read | Recent output from a job |
| `start_service` / `stop_service` | write | Start or stop one supervised service |
| `start_project` / `stop_project` / `restart_project` | write | Manage a project by id, slug, or name |
| `start_server` / `stop_server` | write | Start or stop the whole stack |
| `run_schedule` | write | Run a job now and return its output |
| `set_schedule_enabled` | write | Pause or resume a job |
| `run_command` | opt-in | Run a shell command as root inside Debian |

`run_command` is hidden until **Shell command tool** is enabled, and then advertised to the
client. Keep it off unless the client is trusted: it can do anything root can do in Debian.

## Security

- The default bind address is `127.0.0.1`. LAN access is a separate, explicit toggle.
- Every request needs the bearer token. **New token** rotates it immediately; connected
  clients must be updated.
- The transport is plain HTTP. On a LAN, anyone who can sniff traffic and sees the token can
  call the server. Do not expose the MCP port through Cloudflare Tunnel or a public reverse
  proxy.
- The token is stored in Android's EncryptedSharedPreferences, not in plain preferences.
- MCP has the same privileges as the app. There is no per-tool confirmation dialog, so treat
  a connected client like an SSH session with root inside Debian.

## Limits

- The app must be alive. If Android kills the process, MCP stops until AndroidVPS restarts.
- `run_command` has no PTY. Interactive programs (`nano`, `top`) will not work; use the
  Terminal tab for those.
- Output from `run_command` is capped at 64 KB and the default timeout is 60 seconds
  (1–300 seconds available per call).
- The server does not implement resources, prompts, sampling, or server-initiated
  notifications.

## Troubleshooting

| Symptom | Fix |
| --- | --- |
| `Connection refused` from the laptop | MCP is off, LAN access is off, the phone IP changed, or Android killed the app. Re-enable MCP and start the server. |
| Works on the phone but not on the laptop | Enable **Allow LAN access**, or keep loopback and run `adb forward tcp:8790 tcp:8790`. |
| Browser shows 405 | Normal. The MCP endpoint only accepts `POST`. |
| HTTP 401 | The token is missing, stale, or was rotated. Copy it again from Settings and update the client. |
| Connects but no tools | Call `tools/list`. If `run_command` is missing, enable **Shell command tool** and retry. |
| Port already in use | Pick another port in **Settings → MCP server** and update the client URL. |
| Stops after a while | Disable battery optimisation for AndroidVPS and keep the server running; Android may otherwise freeze or kill the process. |
| Cannot reach the phone on Wi-Fi | Guest networks and AP/client isolation block device-to-device traffic. Use the main network or ADB forwarding. |
