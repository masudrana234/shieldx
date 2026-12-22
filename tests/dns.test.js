import { describe, expect, it } from "vitest";
import { isBlocked, normalizeHostname } from "../worker/blocklist.js";
import { makeNxDomain, readQuestionName } from "../worker/dns.js";

function queryFor(name) {
  const labels = name.split(".").map(label => [label.length, ...new TextEncoder().encode(label)]).flat();
  return new Uint8Array([0x12,0x34,0x01,0x00,0x00,0x01,0,0,0,0,0,0,...labels,0,0,1,0,1]);
}

describe("hostname filtering", () => {
  it("normalizes case, whitespace and trailing dot", () => expect(normalizeHostname(" Example.COM. ")).toBe("example.com"));
  it("blocks exact domains and subdomains", () => {
    expect(isBlocked("doubleclick.net")).toBe(true);
    expect(isBlocked("ads.doubleclick.net")).toBe(true);
  });
  it("does not block unrelated suffixes", () => expect(isBlocked("notdoubleclick.net")).toBe(false));
});
describe("DNS wire helpers", () => {
  it("reads a question hostname", () => expect(readQuestionName(queryFor("example.com"))).toBe("example.com"));
  it("creates an NXDOMAIN response with response bit and rcode 3", () => {
    const result = makeNxDomain(queryFor("blocked.example"));
    expect(result[2] & 0x80).toBe(0x80);
    expect(result[3] & 0x0f).toBe(3);
    expect(result[6]).toBe(0);
  });
});