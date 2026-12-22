// Hostname-based DNS blocklist. Matching is O(number of hostname labels), not O(list size).
export const BLOCKED_DOMAINS = new Set([
  "doubleclick.net",
  "googlesyndication.com",
  "googletagmanager.com",
  "googleadservices.com",
  "adservice.google.com",
  "adnxs.com",
  "an.yandex.ru",
  "outbrain.com",
  "taboola.com"
]);

export function normalizeHostname(hostname = "") {
  return hostname.toLowerCase().trim().replace(/\.$/, "");
}

export function isBlocked(hostname, blocklist = BLOCKED_DOMAINS) {
  let host = normalizeHostname(hostname);
  if (!host) return false;
  while (host) {
    if (blocklist.has(host)) return true;
    const dot = host.indexOf(".");
    if (dot < 0) break;
    host = host.slice(dot + 1);
  }
  return false;
}
