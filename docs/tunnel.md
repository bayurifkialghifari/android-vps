# Cloudflare Tunnel

The tunnel lets you publish a service on the phone without opening a router port or owning a
public IP. AndroidVPS bundles `cloudflared` and runs it as a supervised process. There are
two independent pieces:

1. **Connector token** — runs the tunnel on this phone.
2. **API token (optional)** — lets the app read and write the tunnel's public hostnames and
   DNS records.

You can use the connector token alone and manage hostnames in the Cloudflare dashboard, or
add the API token to manage routes from the app.

## Connector token

1. In Cloudflare Zero Trust, go to **Networks → Tunnels** and create a tunnel.
2. Choose **Install connector** and copy the token after `--token`.
3. In AndroidVPS, open **Tunnel**, paste the token into **Connector token**, and tap
   **Save token**.
4. Start the server. The connector status changes to **Running** when Cloudflare registers
   the connection.

The app runs:

```sh
cloudflared tunnel --no-autoupdate run --token <TOKEN>
```

The token is stored in EncryptedSharedPreferences.

## Route management from the app

Token-mode tunnels are remotely managed: Cloudflare owns the ingress configuration, so the
app edits it through the Cloudflare API instead of a local `config.yml`.

### 1. Create an API token

Open **Cloudflare dashboard → My Profile → API Tokens → Create Token**, or tap
**Create a token** in the app. Use a custom token with these permissions:

In the token editor, create **two policies** — use **Start with an Account policy** for the
first and **Start with a Zone policy** for the second. The permission list changes with the
policy type, so plain `DNS` and `Zone` only appear inside a Zone policy:

| Policy type | Category | Permission | Level |
| --- | --- | --- | --- |
| Account | Cloudflare One / Zero Trust | Cloudflare Tunnel | Edit |
| Account | Account & Billing | Account Settings | Read |
| Zone | DNS & Zones | DNS | Edit |
| Zone | DNS & Zones | Zone | Read |

Set the Account policy to your account and the Zone policy to your domain. If you only see
**DNS Firewall**, **DNS Settings**, and **DNS Views**, you are still in the Account policy —
go back and choose **Start with a Zone policy**; plain **DNS** and **Zone** only appear
there. Do not use a template; create a custom token.

Copy the token once and paste it into **Cloudflare API token** → **Save & connect**.

The app verifies the token, lists the account's tunnels and zones, and loads the selected
tunnel's current ingress. If the account has one tunnel it is selected automatically;
otherwise pick one in **Choose a tunnel**.

The tunnel list shows each connector's status from the last refresh. While the Tunnel screen
is open the app re-reads the list every 15 seconds, so a connector that just registered flips
from `down` to `healthy` without a manual refresh.

### 2. Point the connector at the selected tunnel

If the connector is running with a different tunnel's token, tap
**Use this tunnel for the connector**. The app reads the selected tunnel's token through the
API and restarts `cloudflared` with it, so you do not have to copy the token from the
dashboard. This replaces the stored connector token.

### 3. Add routes

Tap **Add** and enter:

- **Hostname** — a bare name in a zone the token can manage, for example `app.example.com`.
- **Local port** — the port nginx or a project listens on, for example `8080` or `3000`.

Multiple hostnames can point at the same port. Database and admin ports (`2019`, `3306`,
`5432`) are rejected, and a hostname must fall inside one of the account's zones.

### 4. Apply

**Apply routes** writes the tunnel ingress and syncs DNS:

```yaml
ingress:
  - hostname: app.example.com
    service: http://127.0.0.1:8080
  - hostname: api.example.com
    service: http://127.0.0.1:3000
  - service: http_status:404
```

For every route the app creates or updates a proxied CNAME pointing at
`<tunnel-id>.cfargotunnel.com`. Cloudflare pushes the new configuration to the connected
connector, so the tunnel does not need a restart.

Rules that were not created by the app (for example an SSH or non-local service) are
preserved and written back unchanged. Removing a route deletes its DNS record on the next
apply.

### 5. Test

**Test** probes both ends of a route:

- `http://127.0.0.1:<port>/` — is the local app listening?
- `https://<hostname>/` — is the public route working?

The result shows as `Local HTTP 200 · Public HTTP 200`. A public failure usually means DNS
has not propagated yet or the connector is stopped.

## Security

- Treat both tokens as secrets. Anyone with the connector token can run a connector for the
  tunnel; anyone with the API token can edit your DNS and tunnel config.
- Rotate either token if it is ever pasted into a chat, issue, or log.
- The app never writes tokens to logs, diagnostics, or the repository.
- Disconnect in the app to delete the stored API token; delete the connector token before
  handing the device to someone else.
- Never publish database ports.

## Troubleshooting

| Symptom | Cause / fix |
| --- | --- |
| "Provided Tunnel token is not valid" | Wrong or rotated connector token; copy it again |
| "Cloudflare rejected the API token" | Token is invalid, expired, or copied partially; create a new one |
| "The token is missing a permission" | Add the four permissions in the table above |
| "This token cannot see any account" | Add Account Settings → Read, or scope the token to the account |
| "No Cloudflare zone matches …" | The hostname is outside the zones the token can read |
| Connector runs but the site is 502 | Local service is down or on the wrong port |
| Apply succeeds but public test fails | DNS still propagating, or the connector is stopped |
| `localhost` points to the wrong app | Check the route's local port |
| Connection drops on mobile data | Normal; cloudflared reconnects automatically |
| Nothing works on Wi-Fi | Disable client isolation or use mobile data |

## Notes

- cloudflared is Apache-2.0 and is bundled as `libcloudflared.so`.
- The connector uses outbound QUIC/HTTP2; no inbound port is opened.
- The app only edits the selected tunnel; other tunnels in the account are untouched.
- A tunnel is not a backup. The phone can still run out of battery or be killed by the OS.
