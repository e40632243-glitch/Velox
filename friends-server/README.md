# Volex Friends Server

The backend for Volex's in-app **friends list, online presence, and 1:1 DMs**.
It's a ~200-line WebSocket relay: it holds friendships + presence, and passes
messages between players. Because it only ever delivers a message to the
recipient's own connection, **no one can read anyone else's DMs** — which is why
it's the right choice for a public, baked-into-the-launcher friends network.

You (the launcher operator) deploy **one** instance, once. Then bake its URL
into the launcher (`FriendsClient.DEFAULT_SERVER_URL`) so every copy connects
automatically — end users do nothing.

## Deploy it free (pick one)

The included **Dockerfile** works on any container host. Free options that stay
always-on and support WebSockets:

- **Fly.io** — `fly launch` (uses the Dockerfile), free allowance, add a small
  volume if you want `data.json` to persist. Needs a card on file (not charged
  on free usage).
- **Koyeb** — connect this folder as a Docker service, free web instance, no
  card. (No persistent disk on free — friends reset on redeploy unless you add
  a DB.)
- **Google Cloud Run** — deploy the container, generous always-free tier,
  scales to zero (first connection after idle has a small cold start).
- **A cheap VPS** — `docker build -t volex-friends . && docker run -e PORT=8787 -p 8787:8787 volex-friends`, put nginx/Caddy in front for `wss://`.

The host gives you a public URL. Use the **`wss://`** form (secure).

## Point the launcher at it

Two ways:

1. **Baked in (recommended for a public launcher):** edit
   `src/main/java/gg/velox/launcher/social/FriendsClient.java`, set
   `DEFAULT_SERVER_URL = "wss://your-server..."`, and rebuild. Every user
   auto-connects; the Settings field disappears.
2. **Per-user:** leave `DEFAULT_SERVER_URL` empty and have users paste the URL
   into Settings → Friends. Good for testing.

## Verification (anti-impersonation)

By default the relay trusts the Minecraft UUID a client claims — fine for
testing and LAN. For a public network, set **`VERIFY=1`** in the host's
environment. Then the relay confirms each connection actually owns its Minecraft
account using the standard `join` / `hasJoined` handshake (the same one
multiplayer servers use). The player's access token is never sent to the relay —
only to Mojang. Offline accounts can't verify, so they can't use friends when
`VERIFY=1`.

> Test `VERIFY=1` with a real Microsoft-signed-in account before shipping it —
> if the handshake is misconfigured it will reject everyone.

## Run locally

```bash
cd friends-server
npm install
npm start          # ws://localhost:8787
# VERIFY stays off locally so you can test with any UUID.
```

## Notes

- `data.json` holds friends + queued DMs. On hosts with ephemeral disks it
  resets on redeploy — mount a volume or swap in a database if that matters.
- No rate limiting / moderation yet — add it before opening to a large public.
