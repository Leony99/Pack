// A página de pagamento só é seguida se for do Mercado Pago (https, no domínio dele).
import { describe, expect, test } from "vitest";
import { paginaDoMercadoPago } from "./pagina-de-pagamento";

describe("página de pagamento do Mercado Pago", () => {
  test("aceita as páginas do Mercado Pago, inclusive a do sandbox", () => {
    const real = "https://www.mercadopago.com.br/checkout/v1/redirect?pref_id=123";
    const sandbox = "https://sandbox.mercadopago.com.br/checkout/v1/redirect?pref_id=123";
    expect(paginaDoMercadoPago(real)).toBe(real);
    expect(paginaDoMercadoPago(sandbox)).toBe(sandbox);
  });

  test("recusa outros domínios, http e endereços inválidos", () => {
    expect(paginaDoMercadoPago("https://mercadopago.com.br.golpe.com/pagar")).toBe("");
    expect(paginaDoMercadoPago("https://falsomercadopago.com.br/pagar")).toBe("");
    expect(paginaDoMercadoPago("http://www.mercadopago.com.br/pagar")).toBe("");
    expect(paginaDoMercadoPago("javascript:alert(1)")).toBe("");
    expect(paginaDoMercadoPago("não é endereço")).toBe("");
    expect(paginaDoMercadoPago(null)).toBe("");
  });
});
