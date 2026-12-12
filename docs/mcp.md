# MCP server

AndroidVPS can expose a small [Model Context Protocol](https://modelcontextprotocol.io)
server, so an AI client can inspect and manage the phone's Debian stack. It is optional and
off by default.

Turn it on in **Settings → MCP server**. The server starts inside the app process, so keep
AndroidVPS running (the foreground server service keeps the process alive) when you want it
reachable in the background.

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

Generic streamable-HTTP configuration:

```json
{
  "mcpServers": {
    "androidvps": {
      "type": "http",
      "url": "http://127.0.0.1:8790/mcp",
      "headers": {
        "Authorization": "Bearer <token>"
      }
    }
  }
}
```

Claude Code:

```sh
claude mcp add --transport http androidvps http://127.0.0.1:8790/mcp \
  --header "Authorization: Bearer <token>"
```

From a laptop on the same network, either enable **Allow LAN access** and use
`http://<phone-ip>:8790/mcp`, or keep it loopback and forward the port over ADB:

```sh
adb forward tcp:8790 tcp:8790
```

Then point the client at `http://127.0.0.1:8790/mcp`.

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
| Connection refused | MCP is off, or the app process was killed; enable it again |
| HTTP 401 | The token changed or the `Authorization` header is missing |
| Works on the phone but not the laptop | Enable LAN access or run `adb forward` |
| `run_command` missing | Enable **Shell command tool** in Settings, then retry `tools/list` |
| Port already in use | Pick another port in Settings → MCP server |
