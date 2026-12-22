import { BLOCKED_DOMAINS, isBlocked } from "./blocklist.js";
import { makeNxDomain, readQuestionName } from "./dns.js";

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Accept",
  "Access-Control-Expose-Headers": "X-ShieldX-Blocked"
};

function json(data, status = 200) {
  return new Response(JSON.stringify(data, null, 2), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", ...CORS }
  });
}

function decodeBase64Url(value) {
  const base64 = value.replace(/-/g, "+").replace(/_/g, "/");
  const padded = base64 + "=".repeat((4 - base64.length % 4) % 4);
  const binary = atob(padded);
  return Uint8Array.from(binary, c => c.charCodeAt(0));
}

const NSFW_LIST_URL = "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/nsfw.txt";
const NSFW_CACHE_KEY = new Request("https://shieldx-internal.invalid/cache/nsfw-v2");

async function getNsfwDomains() {
  const cache = caches.default;
  try {
    const cached = await cache.match(NSFW_CACHE_KEY);
    if (cached) return new Set((await cached.text()).split("\n").filter(Boolean));

    const response = await fetch(NSFW_LIST_URL, {
      headers: { "user-agent": "ShieldX-DNS/0.4 (+https://github.com/masudrana234/shieldx)" },
      cf: { cacheTtl: 21600, cacheEverything: true }
    });
    if (!response.ok) throw new Error("NSFW feed HTTP " + response.status);

    const source = await response.text();
    const domains = new Set();
    for (const raw of source.split(/\r?\n/)) {
      const line = raw.trim();
      if (!line || line.startsWith("!") || line.startsWith("#") || line.startsWith("[")) continue;
      const adblock = line.match(/^\|\|([a-z0-9.-]+)\^/i);
      if (adblock) {
        domains.add(adblock[1].toLowerCase());
        continue;
      }
      const hosts = line.match(/^(?:0\.0\.0\.0|127\.0\.0\.1)\s+([a-z0-9.-]+)$/i);
      if (hosts) domains.add(hosts[1].toLowerCase());
    }
    if (domains.size < 1000) throw new Error("NSFW feed parsed unexpectedly small");
    await cache.put(NSFW_CACHE_KEY, new Response([...domains].join("\n"), {
      headers: { "content-type": "text/plain", "cache-control": "public, max-age=21600" }
    }));
    return domains;
  } catch {
    const cached = await cache.match(NSFW_CACHE_KEY);
    if (cached) return new Set((await cached.text()).split("\n").filter(Boolean));
    return new Set();
  }
}

async function handleDns(request, env) {
  let query;
  if (request.method === "POST") {
    const contentType = request.headers.get("content-type") || "";
    if (!contentType.toLowerCase().includes("application/dns-message")) {
      return new Response("Content-Type must be application/dns-message", { status: 415, headers: CORS });
    }
    query = new Uint8Array(await request.arrayBuffer());
  } else {
    const encoded = new URL(request.url).searchParams.get("dns");
    if (!encoded) return new Response("Missing dns query parameter", { status: 400, headers: CORS });
    query = decodeBase64Url(encoded);
  }

  if (query.length < 12 || query.length > 4096) {
    return new Response("Invalid DNS message size", { status: 400, headers: CORS });
  }

  let hostname;
  try {
    hostname = readQuestionName(query);
  } catch {
    return new Response("Malformed DNS question", { status: 400, headers: CORS });
  }

  const params = new URL(request.url).searchParams;
  const requestedLevel = params.get("level") || (params.get("adult") === "1" ? "moderate" : "basic");
  const level = ["basic", "moderate", "strong"].includes(requestedLevel) ? requestedLevel : "basic";
  const adultEnabled = level !== "basic";
  const blockedByStandard = isBlocked(hostname, BLOCKED_DOMAINS);
  const blockedByAdult = adultEnabled && isBlocked(hostname, await getNsfwDomains());

  if (blockedByStandard || blockedByAdult) {
    return new Response(makeNxDomain(query), {
      status: 200,
      headers: {
        ...CORS,
        "content-type": "application/dns-message",
        "cache-control": "public, max-age=60",
        "X-ShieldX-Blocked": "1"
      }
    });
  }

  // CleanBrowsing applies DNS-level search/video restrictions: Adult filter
  // enforces Google/Bing SafeSearch; Family filter additionally restricts YouTube.
  // Do not silently downgrade a protected level to an unrestricted resolver.
  const upstream = level === "strong"
    ? "https://doh.cleanbrowsing.org/doh/family-filter/"
    : level === "moderate"
      ? "https://doh.cleanbrowsing.org/doh/adult-filter/"
      : (env.UPSTREAM_DOH || "https://cloudflare-dns.com/dns-query");
  const upstreamResponse = await fetch(upstream, {
    method: "POST",
    headers: { "content-type": "application/dns-message", "accept": "application/dns-message" },
    body: query
  });
  return new Response(upstreamResponse.body, {
    status: upstreamResponse.status,
    headers: {
      ...CORS,
      "content-type": "application/dns-message",
      "cache-control": upstreamResponse.headers.get("cache-control") || "no-store"
    }
  });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
    if (url.pathname === "/health") return json({ ok: true, service: "ShieldX DNS", version: "0.5.0" });
    if (url.pathname === "/") return json({
      name: "ShieldX DNS",
      status: "running",
      version: "0.4.0",
      features: ["encrypted-dns", "ad-tracker-filter", "adult-filter", "google-bing-safesearch", "youtube-restricted-mode"],
      blockedDomainCount: BLOCKED_DOMAINS.size
    });
    if (url.pathname === "/dns-query" && ["GET", "POST"].includes(request.method)) {
      try {
        return await handleDns(request, env);
      } catch {
        return new Response("DNS processing failed", { status: 502, headers: CORS });
      }
    }
    return json({ error: "Not found" }, 404);
  }
};
