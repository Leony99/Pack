// Compra: cupom, frete, carrinho, criação do pedido e confirmação.
// A API real precisa recalcular tudo (preço, estoque, cupom e frete): nada que vem do navegador é confiável.
import {
  freeShippingFrom,
  paidOnlyOptions,
  paymentMethods,
  shippingOptions,
  type CheckoutAddress,
  type Coupon,
  type Order,
  type ShippingOption,
} from "@/data";
import { calculateTotals, money } from "@/lib/checkout";
import { cpfValido, numerosDoCpf } from "@/lib/cpf";
import {
  conferirPagamentoNaApi,
  cupomNaApi,
  finalizarPedidoNaApi,
  freteDaApi,
  pagarPedidoNaApi,
} from "./compra-api";
import { pedidoDoClienteNaApi } from "./conta-api";
import { USA_API } from "./modo";
import { pedidosDaSessao, sessao, simularLatencia, state } from "./simulacao";

/** Confere um cupom: vale até o fim do dia da validade. */
export async function validateCoupon(code: string): Promise<Coupon | null> {
  // PACK API: não há validação pública de cupom. O código vai no checkout (codigoCupom do
  // POST /api/v1/customers/{id}/orders), que recusa cupom inválido ou vencido. Antes do pedido, o cliente
  // logado confere em GET /api/v1/coupons/validar (erros contam no limite de 5 por 15 minutos).
  if (USA_API) return cupomNaApi({ data: code });
  const codigo = code.trim().toUpperCase();
  const vigente = (c: Coupon) =>
    !c.validUntil || new Date(`${c.validUntil.slice(0, 10)}T23:59:59Z`).getTime() >= Date.now();
  return state.coupons.find((c) => c.code === codigo && vigente(c)) ?? null;
}

/** Uma peça para a cotação: o produto, a variante (quando houver), a quantidade e o preço (só na simulação). */
export type PecaDoFrete = { productId: string; variantId?: string; qty: number; price: number };

/**
 * Opções de frete para o CEP e as peças; a mais barata sai grátis quando os produtos somam pelo menos
 * o valor de frete grátis.
 */
export async function quoteShipping(cep: string, pecas: PecaDoFrete[]): Promise<ShippingOption[]> {
  // PACK API: POST /api/v1/frete { cep, itens: [{ produtoId, varianteId, quantidade }] }. O preço sai do
  // Melhor Envio, pelo peso e pelas medidas de cada produto (sem token, da tabela por região). O pedido
  // refaz a mesma conta com o carrinho guardado na API.
  if (!/^\d{8}$/.test(cep)) throw new Error("CEP inválido");
  if (!pecas.length) throw new Error("Adicione uma peça para calcular o frete.");
  if (USA_API) return freteDaApi({ data: { cep, pecas } });
  await simularLatencia(400);
  const subtotal = pecas.reduce((soma, p) => soma + p.price * p.qty, 0);
  const gratis = subtotal >= freeShippingFrom;
  return shippingOptions.map((o) =>
    gratis && !paidOnlyOptions.includes(o.label) ? { ...o, price: 0 } : o,
  );
}

/* ------------------------------------------------------------------ carrinho */

export type CartLine = { productId: string; size: string; qty: number };

/**
 * O carrinho do cliente logado na API (GET, POST, PATCH e DELETE em /api/v1/customers/{id}/cart):
 * o CartProvider (lib/cart.tsx) usa estas funções. Sem login, o carrinho fica no navegador e vai para a
 * API quando o cliente entra.
 */
export {
  adicionarAoCarrinhoNaApi,
  carrinhoDaApi,
  esvaziarCarrinhoNaApi,
  mudarQuantidadeNaApi,
  removerDoCarrinhoNaApi,
} from "./compra-api";

/* -------------------------------------------------------------------- pedido */

/**
 * Começo da mensagem de quando o frete refeito no pedido não é o que o cliente viu (a API manda
 * "O frete mudou para R$ 39,90. Confira e conclua de novo"): o checkout calcula o frete de novo.
 */
export const FRETE_MUDOU = "O frete mudou para";

export type OrderPayload = {
  items: CartLine[];
  couponCode?: string;
  /** O id da opção de entrega escolhida (ShippingOption.id). */
  shipping: string;
  /** O preço da entrega que o cliente viu: se o refeito for outro, o pedido é recusado com o preço novo. */
  shippingPrice: number;
  address: CheckoutAddress;
  /** Com a API: o endereço salvo da conta (o checkout salva antes o endereço digitado). */
  addressId?: string;
  /** Com a API: o CPF de quem recebe (a etiqueta do envio exige); fica guardado na conta. */
  cpf?: string;
  payment: "pix" | "card";
};

/** Cria o pedido e devolve a URL do pagamento (vazia na simulação). */
export async function createOrder(
  payload: OrderPayload,
): Promise<{ orderId: string; checkoutUrl: string }> {
  // PACK API: POST /api/v1/customers/{id}/orders { addressId, frete, freteValor, codigoCupom, cpf }. O pedido sai
  // do carrinho guardado na API (não dos itens enviados) e nasce AGUARDANDO_PAGAMENTO; o pagamento é outra
  // chamada (POST /api/v1/orders/{id}/payment { metodo, valor }), que devolve a página do Mercado Pago
  // (checkoutUrl). Sem o Mercado Pago na API, o pagamento sai aprovado na hora (simulado) e não há página.
  if (!payload.items.length) throw new Error("Seu carrinho está vazio.");
  if (USA_API) {
    if (!/^[A-Za-z0-9_-]{1,20}$/.test(payload.shipping))
      throw new Error("Selecione uma opção de entrega.");
    if (!payload.addressId) throw new Error("Escolha o endereço de entrega.");
    if (!payload.cpf || !cpfValido(payload.cpf))
      throw new Error("Informe um CPF válido: a transportadora pede o documento de quem recebe.");
    return finalizarPedidoNaApi({
      data: {
        frete: payload.shipping,
        freteValor: payload.shippingPrice,
        pagamento: payload.payment,
        cupom: payload.couponCode,
        addressId: payload.addressId,
        cpf: numerosDoCpf(payload.cpf),
      },
    });
  }

  const items = payload.items.map((line) => {
    const product = state.products.find((p) => p.id === line.productId && p.active !== false);
    if (!product || !Number.isInteger(line.qty) || line.qty < 1)
      throw new Error("Item inválido no pedido.");
    return { ...product, size: line.size, qty: line.qty };
  });

  // soma as linhas do mesmo produto e tamanho antes de conferir o estoque
  const pedidoPorTamanho = new Map<string, number>();
  for (const item of items) {
    const chave = `${item.id}:${item.size}`;
    const total = (pedidoPorTamanho.get(chave) ?? 0) + item.qty;
    pedidoPorTamanho.set(chave, total);
    if ((item.stock?.[item.size] ?? 0) < total)
      throw new Error(`Estoque insuficiente: ${item.name} (${item.size}).`);
  }

  const subtotal = items.reduce((sum, item) => sum + item.price * item.qty, 0);
  const pecas = items.map((i) => ({ productId: i.id, qty: i.qty, price: i.price }));
  const shipping = (await quoteShipping(payload.address.cep, pecas)).find(
    (option) => option.id === payload.shipping,
  );
  if (!shipping) throw new Error("Selecione uma opção de entrega.");
  if (shipping.price !== payload.shippingPrice)
    throw new Error(`${FRETE_MUDOU} ${money(shipping.price)}. Confira e conclua de novo`);
  const coupon = payload.couponCode ? await validateCoupon(payload.couponCode) : null;
  if (payload.couponCode && !coupon) throw new Error("Cupom inválido.");

  const totals = calculateTotals(subtotal, coupon, shipping.price);
  const orderId = `PACK-${crypto.randomUUID().slice(0, 8).toUpperCase()}`;
  pedidosDaSessao.set(orderId, {
    id: orderId,
    customer: { name: payload.address.name, email: payload.address.email },
    items,
    address: payload.address,
    shipping,
    payment: payload.payment,
    subtotal: totals.subtotal,
    discount: totals.discount,
    total: totals.total,
    status: "Pedido simulado",
    customerId: sessao.cliente?.id,
    createdAt: new Date().toISOString(),
    tracking: "",
  });

  for (const item of items) {
    const product = state.products.find((p) => p.id === item.id);
    if (product?.stock) product.stock[item.size] = (product.stock[item.size] ?? 0) - item.qty;
  }
  return { orderId, checkoutUrl: "" };
}

/**
 * Paga um pedido que aguarda pagamento: devolve a página do Mercado Pago (vazia se a API aprovou na hora,
 * sem o Mercado Pago). Só com a API: na demonstração, todo pedido já nasce simulado.
 */
export async function payOrder(
  orderId: string,
  payment: "pix" | "card",
): Promise<{ checkoutUrl: string }> {
  // PACK API: POST /api/v1/orders/{id}/payment { metodo, valor } (pode ser pedido de novo enquanto não pago)
  if (!USA_API) throw new Error("Pagamento disponível só com a loja ligada à API.");
  return pagarPedidoNaApi({ data: { orderId, pagamento: payment } });
}

/**
 * Confere no Mercado Pago se o pedido foi pago (a volta da página de pagamento) e devolve o pedido
 * atualizado. Só com a API.
 */
export async function checkPayment(orderId: string): Promise<Order> {
  // PACK API: POST /api/v1/orders/{id}/payment/conferir (o dono do pedido)
  if (!USA_API) throw new Error("Pagamento disponível só com a loja ligada à API.");
  return conferirPagamentoNaApi({ data: orderId });
}

/** Um pedido (a confirmação depois do checkout). */
export async function getOrder(id: string): Promise<Order | null> {
  // PACK API: GET /api/v1/orders/{id} (dono do pedido ou equipe).
  if (USA_API) return pedidoDoClienteNaApi({ data: id });
  return pedidosDaSessao.get(id) ?? state.orders.find((order) => order.id === id) ?? null;
}

/** Formas de pagamento do checkout. */
export async function getPaymentMethods() {
  // PACK API: os métodos são o enum PaymentMetodo; não há rota que os liste (fica no frontend).
  return paymentMethods;
}

/** Devolve ao estoque os itens de um pedido criado nesta visita (cancelamento). */
export function devolverAoEstoque(order: Order): void {
  if (!pedidosDaSessao.has(order.id)) return;
  for (const item of order.items) {
    const product = state.products.find((p) => p.id === item.id);
    if (product?.stock) product.stock[item.size] = (product.stock[item.size] ?? 0) + item.qty;
  }
}
