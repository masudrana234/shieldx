# ShieldX

ShieldX is an experimental DNS-based domain protection project. It aims to block known advertising, tracking, and malicious domains through a configurable DNS filtering service.

## Current MVP
- Cloudflare Worker DNS-over-HTTPS endpoint (`/dns-query`)
- Starter domain blocklist with NXDOMAIN responses for blocked names
- Health endpoint (`/health`)
- Lightweight dashboard for service health and endpoint details
- Android companion app shell for copying the DNS-over-HTTPS endpoint
- Unit tests for hostname normalization and filtering

## Architecture
```
Android / browser with DoH support
              |
              v
       Cloudflare Worker
         /dns-query
              |
       Blocklist check
         /       \
      blocked   allowed
        |          |
      NXDOMAIN   Cloudflare DoH upstream
```

## Important limitations
- This MVP is not a complete antivirus or firewall.
- The starter blocklist is intentionally small and must not be treated as comprehensive.
- The Android app is a companion utility only; it does not create a VPN or intercept all device traffic.
- Android's built-in Private DNS uses DNS-over-TLS, not this app's DNS-over-HTTPS endpoint. Use a compatible DoH client/browser to test the endpoint.
- Do not use this project as the only security layer for sensitive systems.

## Quick start
Requirements: Node.js 20+ and npm.

```bash
npm install
npm test
npm run dev
```

Deploy the Worker with Wrangler:

```bash
npx wrangler login
npm run deploy
```

After deployment, configure a DoH-capable client with:
```
https://YOUR-WORKER.your-subdomain.workers.dev/dns-query
```

## Configuration
Edit `worker/blocklist.js` to add or remove blocked domains. Add exact hostnames, without URL paths.

## License
MIT
