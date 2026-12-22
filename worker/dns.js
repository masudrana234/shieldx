// Minimal DNS wire-format helpers for standard single-question queries.
export function readQuestionName(packet) {
  if (!(packet instanceof Uint8Array) || packet.length < 17) {
    throw new Error("Invalid DNS packet");
  }
  let offset = 12;
  const labels = [];
  while (offset < packet.length) {
    const length = packet[offset++];
    if (length === 0) break;
    // Compression pointers in the question name are not expected in client queries.
    if ((length & 0xc0) !== 0 || length > 63 || offset + length > packet.length) {
      throw new Error("Unsupported or malformed DNS question name");
    }
    labels.push(new TextDecoder().decode(packet.slice(offset, offset + length)));
    offset += length;
  }
  if (!labels.length || offset + 4 > packet.length) throw new Error("Incomplete DNS question");
  return labels.join(".").toLowerCase();
}

export function makeNxDomain(packet) {
  const response = packet.slice();
  if (response.length < 12) throw new Error("Invalid DNS packet");
  const flags = (response[2] << 8) | response[3];
  const nextFlags = (flags | 0x8000 | 0x0080) & 0xfff0;
  const finalFlags = nextFlags | 0x0003;
  response[2] = (finalFlags >> 8) & 0xff;
  response[3] = finalFlags & 0xff;
  response[6] = 0; response[7] = 0;
  response[8] = 0; response[9] = 0;
  response[10] = 0; response[11] = 0;
  return response;
}