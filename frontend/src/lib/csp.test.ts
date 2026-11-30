import { describe, expect, it } from "vitest";
import { gerarNonce, politicaDeSeguranca } from "./csp";

describe("CSP", () => {
  it("gera um nonce novo e longo a cada chamada", () => {
    const a = gerarNonce();
    const b = gerarNonce();
    expect(a).not.toBe(b);
    expect(a).toMatch(/^[A-Za-z0-9+/]{22}==$/);
  });

  it("só libera scripts com o nonce da resposta", () => {
    const politica = politicaDeSeguranca("abc123");
    expect(politica).toContain("script-src 'self' 'nonce-abc123' 'strict-dynamic'");
    expect(politica).not.toMatch(/script-src[^;]*unsafe-inline/);
    expect(politica).not.toContain("unsafe-eval");
  });

  it("mantém o bloqueio de iframe e libera as fotos do bucket", () => {
    const politica = politicaDeSeguranca("x");
    expect(politica).toContain("frame-ancestors 'none'");
    expect(politica).toContain("object-src 'none'");
    expect(politica).toContain("https://storage.googleapis.com");
  });
});
