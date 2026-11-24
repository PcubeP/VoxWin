# Using voxwin over the internet (Tailscale)

voxwin speaks plain WebSockets and is designed for a trusted local network. To
use it from your phone over the internet (e.g. on mobile data, away from home),
the simplest, free, and reliable way is to put your phone and PC on the same
**Tailscale** tailnet — a private encrypted network — and point the app at the
PC's Tailscale IP exactly as if it were on your LAN.

## Why Tailscale (and why not port-forwarding)

Most home and mobile ISPs now use **CGNAT**, which means your router has no real
public IP and classic port-forwarding silently fails. Tailscale sidesteps this
entirely: it builds a direct peer-to-peer tunnel where possible and falls back
to relay servers (DERP) when NAT prevents it, so it works even under CGNAT with
**no port-forwarding and no dynamic DNS**.

Open-source note: the Tailscale **client** is open source (BSD-3); the
coordination server is proprietary but free for personal use, and it never sees
your traffic — all data is end-to-end encrypted between your own devices. If you
want a 100% open-source control plane, you can later self-host **Headscale** and
point the same clients at it; the steps below are otherwise identical.

## One-time setup

1. **Install Tailscale on the PC** (the machine running the voxwin daemon):
   <https://tailscale.com/download/windows>. Sign in.
2. **Install Tailscale on the phone** (Play Store) and sign in with the **same
   account**. Both devices now share one tailnet.
3. **Find the PC's tailnet IP** — it looks like `100.x.y.z`:
   ```
   tailscale ip -4
   ```
   (or read it from the Tailscale admin console / the phone app's machine list).
   This IP is stable, so you only look it up once.

## Secure the daemon before you expose it

Reaching the PC from anywhere means a weak setup is now a real risk. Do both:

1. **Set a strong token** (anything long and random), then start a fresh shell so
   it takes effect:
   ```
   setx VOXWIN_TOKEN "a-long-random-string-you-choose"
   ```
2. **Enable TLS encryption** for this session (PowerShell):
   ```
   $env:VOXWIN_TLS = "1"
   ```
   or persist it with `setx VOXWIN_TLS "1"`.

Then start the daemon (`voxwin-daemon.exe`). With `VOXWIN_TLS=1`, **both** the
control channel (8787) and the screen-stream channel (8788) use `wss://`, and the
stream now also requires your token — so a signed, hardened build is safe on the
tailnet.

## Connect from the app

In the voxwin app, LAN/Internet tab:

| Field | Value |
|---|---|
| Host / IP | the PC's Tailscale IP, e.g. `100.x.y.z` |
| Port | `8787` |
| Token | the strong `VOXWIN_TOKEN` you set |
| Secure (wss://) | **on** (matches `VOXWIN_TLS=1`) |

Tap **Connect**. To prove it works over the internet (not just LAN), turn the
phone's **Wi-Fi off** so it's on mobile data, then connect. Voice, touchpad,
keyboard, gamepad, and the Desktop (screen) tab all work the same as on LAN.

## Security notes

- **Keep it on the tailnet.** Do **not** port-forward 8787/8788 to the public
  internet. Tailscale already gives you a private, authenticated, encrypted path;
  exposing the raw ports removes that protection.
- The daemon prints a loud warning while it's still using the default
  `voxwin-dev` token — don't ignore it for internet use.
- The Android client accepts the daemon's self-signed certificate without
  verifying it (fine inside the tailnet, where the network itself is already
  authenticated). True certificate pinning is a possible future hardening.
- Prefer keeping Tailscale's own access controls tight (only your devices in the
  tailnet).

## Fully open-source variant (optional)

Replace the Tailscale coordination server with self-hosted **Headscale**
(<https://github.com/juanfont/headscale>) and keep using the open-source
Tailscale clients, pointed at your Headscale URL. This needs a host with a public
endpoint (e.g. a free-tier VM); everything else above is unchanged.
