import { BLOCKED_DOMAINS, isBlocked } from "./blocklist.js";
import { makeNxDomain, readQuestionName } from "./dns.js";

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Accept"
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

  if (isBlocked(hostname, BLOCKED_DOMAINS)) {
    return new Response(makeNxDomain(query), {
      status: 200,
      headers: {
        ...CORS,
        "content-type": "application/dns-message",
        "cache-control": "public, max-age=60"
      }
    });
  }

  const upstream = env.UPSTREAM_DOH || "https://cloudflare-dns.com/dns-query";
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
    if (url.pathname === "/health") return json({ ok: true, service: "ShieldX DNS", version: "0.1.0" });
    if (url.pathname === "/") return json({
      name: "ShieldX DNS",
      status: "running",
      endpoints: { health: "/health", doh: "/dns-query" },
      blockedDomainCount: BLOCKED_DOMAINS.size
    });
    if (url.pathname === "/dns-query" && ["GET", "POST"].includes(request.method)) {
      try { return await handleDns(request, env); }
      catch { return new Response("DNS processing failed", { status: 502, headers: CORS }); }
    }
    return json({ error: "Not found" }, 404);
  }
};