const endpoint = process.env.SHIELDX_DOH_URL || "https://shieldx-dns.masudagent.workers.dev/dns-query";

function dnsQuery(hostname, id) {
  const labels = hostname.split(".");
  const bytes = [id >> 8, id & 255, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0];
  for (const label of labels) {
    const encoded = new TextEncoder().encode(label);
    if (!encoded.length || encoded.length > 63) throw new Error("Invalid DNS label");
    bytes.push(encoded.length, ...encoded);
  }
  bytes.push(0, 0, 1, 0, 1);
  return Uint8Array.from(bytes);
}

function parseResponse(bytes, expectedId) {
  if (bytes.length < 12) throw new Error("DNS response is too short");
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const id = view.getUint16(0);
  const flags = view.getUint16(2);
  if (id !== expectedId) throw new Error(`DNS transaction ID mismatch: ${id}`);
  if (!(flags & 0x8000)) throw new Error("Response is not marked as a DNS response");
  return { rcode: flags & 0x000f, answers: view.getUint16(6) };
}

async function lookup(hostname, id) {
  const query = dnsQuery(hostname, id);
  const encoded = Buffer.from(query).toString("base64url");
  const response = await fetch(`${endpoint}?dns=${encoded}`, {
    headers: { accept: "application/dns-message" }
  });
  if (!response.ok) throw new Error(`${hostname}: HTTP ${response.status}`);
  const type = response.headers.get("content-type") || "";
  if (!type.includes("application/dns-message")) {
    throw new Error(`${hostname}: unexpected content-type ${type}`);
  }
  return parseResponse(new Uint8Array(await response.arrayBuffer()), id);
}

const blocked = await lookup("doubleclick.net", 0x5348);
if (blocked.rcode !== 3) {
  throw new Error(`Expected doubleclick.net to return NXDOMAIN (rcode 3), got ${blocked.rcode}`);
}
console.log("PASS: doubleclick.net is blocked (NXDOMAIN)");

const allowed = await lookup("example.com", 0x5349);
if (allowed.rcode !== 0 || allowed.answers < 1) {
  throw new Error(`Expected example.com to resolve (NOERROR with answers), got rcode=${allowed.rcode}, answers=${allowed.answers}`);
}
console.log(`PASS: example.com resolves (NOERROR, ${allowed.answers} answer(s))`);
