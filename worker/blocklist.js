// Starter blocklist only. Keep entries as hostnames, not URLs.
export const BLOCKED_DOMAINS = new Set([
  "doubleclick.net",
  "googlesyndication.com",
  "googletagmanager.com",
  "googleadservices.com",
  "adservice.google.com",
  "adnxs.com",
  " an.yandex.ru".trim(),
  "outbrain.com",
  "taboola.com",
  "malware.testing.google.test"
]);

export function normalizeHostname(hostname = "") {
  return hostname.toLowerCase().trim().replace(/\\.$/, "");
}

export function isBlocked(hostname, blocklist = BLOCKED_DOMAINS) {
  const host = normalizeHostname(hostname);
  if (!host) return false;
  for (const domain of blocklist) {
    const entry = normalizeHostname(domain);
    if (host === entry || host.endsWith("." + entry)) return true;
  }
  return false;
}