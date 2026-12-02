/**
 * A página de pagamento que a API devolveu, só se for mesmo do Mercado Pago: https e no domínio dele
 * (mercadopago.com.br, mercadopago.com ou mercadolivre.com.br, com ou sem subdomínio, como o do sandbox).
 * Senão, vazia: um endereço estranho na resposta nunca vira um redirecionamento para fora da loja.
 */
export function paginaDoMercadoPago(url: string | null | undefined): string {
  if (!url) return "";
  try {
    const endereco = new URL(url);
    const dominio = endereco.hostname;
    const doMercadoPago = /(^|\.)(mercadopago|mercadolivre)\.com(\.br)?$/.test(dominio);
    return endereco.protocol === "https:" && doMercadoPago ? endereco.toString() : "";
  } catch {
    return "";
  }
}
