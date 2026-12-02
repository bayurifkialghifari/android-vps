# Cloudflare Tunnel

The tunnel lets you publish a service on the phone without opening a router port or
owning a public IP. AndroidVPS bundles `cloudflared` and runs it as a supervised process.

## Token mode (available)

1. In Cloudflare Zero Trust, go to **Networks → Tunnels** and create a tunnel.
2. Choose **Install connector** and copy the token after `--token`.
3. In AndroidVPS, open **Tunnel**, paste the token, and tap **Save token**.
4. Add a **Public hostname** in the Cloudflare dashboard:
   - `app.example.com` → `http://localhost:8080` for nginx/PHP
   - `api.example.com` → `http://localhost:3000` for the Node demo
5. Start the server. The connector status changes to **Running** when Cloudflare
   registers the connection.

The app runs:

```sh
cloudflared tunnel --no-autoupdate run --token <TOKEN>
```

Token mode is simple because routing stays in the dashboard. The app only needs the
token, and the token is stored in EncryptedSharedPreferences.

### Security

- Treat the token as a secret. Anyone with it can run a connector for your tunnel.
- Rotate the token in the dashboard if it is ever pasted into a chat, issue, or log.
- The app never writes the token to logs or the repository.
- Delete the token in the app before handing the device to someone else.

## Named tunnel mode (planned)

Named mode will let the app own the ingress configuration:

```
tunnel: <uuid>
credentials-file: /root/.cloudflared/<uuid>.json

ingress:
  - hostname: app.example.com
    service: http://localhost:8080
  - hostname: api.example.com
    service: http://localhost:3000
  - service: http_status:404
```

The UI will provide hostname → local port rows, validate the config, and restart the
connector. Until then, use token mode and configure hostnames in the dashboard.

## Troubleshooting

| Symptom | Cause / fix |
| --- | --- |
| "Provided Tunnel token is not valid" | Wrong or rotated token; copy it again |
| Connector runs but the site is 502 | Local service is down or on the wrong port |
| `localhost` points to the wrong app | Check the public hostname's service URL |
| Connection drops on mobile data | Normal; cloudflared reconnects automatically |
| Nothing works on Wi-Fi | Disable client isolation or use mobile data |
| Token field is empty after restart | Token was cleared or the app data was reset |

## Notes

- cloudflared is Apache-2.0 and is bundled as `libcloudflared.so`.
- The connector uses outbound QUIC/HTTP2; no inbound port is opened.
- Do not expose database ports through the tunnel.
- A tunnel is not a backup. The phone can still run out of battery or be killed by the OS.
