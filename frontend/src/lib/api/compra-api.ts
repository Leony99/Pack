// Compra na Pack API: funções de servidor (createServerFn). O carrinho e o pedido são do cliente logado
// (token no cookie httpOnly); o frete é público. Preço, estoque, cupom e frete são sempre recalculados
// pela API: o que vem do navegador só diz o que o cliente escolheu.
import { createServerFn } from "@tanstack/react-start";
import type { ShippingOption } from "@/data/types";
import {
  cupomDaApi,
  itemDoCarrinhoDaApi,
  pedidoDaApi,
  type ItemDoCarrinhoDaApi,
  type PedidoDaApi,
} from "./adaptadores";
import { ErroDaApi } from "./erros";
import { paginaDoMercadoPago } from "./pagina-de-pagamento";
import { chamarApi, idDaSessao } from "./server/http";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
/** A API aceita até 99 unidades de cada item no carrinho. */
const MAXIMO_POR_ITEM = 99;

type CarrinhoDaApi = { itens: ItemDoCarrinhoDaApi[] };

function clienteLogado(): string {
  const id = idDaSessao("cliente");
  if (!id) throw new ErroDaApi(401, "Entre na sua conta para continuar.");
  return id;
}

function uuid(valor: unknown): string {
  if (typeof valor !== "string" || !UUID.test(valor)) throw new ErroDaApi(400, "Id inválido.");
  return valor;
}

function quantidade(valor: unknown): number {
  if (!Number.isInteger(valor) || (valor as number) < 1 || (valor as number) > MAXIMO_POR_ITEM)
    throw new ErroDaApi(400, `A quantidade vai de 1 a ${MAXIMO_POR_ITEM}.`);
  return valor as number;
}

function campos(entrada: unknown): Record<string, unknown> {
  return (entrada ?? {}) as Record<string, unknown>;
}

const itens = (c: CarrinhoDaApi) => c.itens.map(itemDoCarrinhoDaApi);
const rotaDoCarrinho = (id: string) => `/api/v1/customers/${id}/cart`;

/* ------------------------------------------------------------------ carrinho */

export const carrinhoDaApi = createServerFn({ method: "GET" }).handler(async () => {
  const id = clienteLogado();
  return itens(await chamarApi<CarrinhoDaApi>(rotaDoCarrinho(id), { sessao: "cliente" }));
});

/** Soma a variante ao carrinho (a API junta na mesma linha e confere o estoque). */
export const adicionarAoCarrinhoNaApi = createServerFn({ method: "POST" })
  .validator((e: unknown) => ({
    variantId: uuid(campos(e)["variantId"]),
    quantidade: quantidade(campos(e)["quantidade"]),
  }))
  .handler(async ({ data }) => {
    const id = clienteLogado();
    return itens(
      await chamarApi<CarrinhoDaApi>(`${rotaDoCarrinho(id)}/items`, {
        method: "POST",
        sessao: "cliente",
        body: data,
      }),
    );
  });

export const mudarQuantidadeNaApi = createServerFn({ method: "POST" })
  .validator((e: unknown) => ({
    itemId: uuid(campos(e)["itemId"]),
    quantidade: quantidade(campos(e)["quantidade"]),
  }))
  .handler(async ({ data }) => {
    const id = clienteLogado();
    return itens(
      await chamarApi<CarrinhoDaApi>(`${rotaDoCarrinho(id)}/items/${data.itemId}`, {
        method: "PATCH",
        sessao: "cliente",
        body: { quantidade: data.quantidade },
      }),
    );
  });

export const removerDoCarrinhoNaApi = createServerFn({ method: "POST" })
  .validator(uuid)
  .handler(async ({ data }) => {
    const id = clienteLogado();
    return itens(
      await chamarApi<CarrinhoDaApi>(`${rotaDoCarrinho(id)}/items/${data}`, {
        method: "DELETE",
        sessao: "cliente",
      }),
    );
  });

export const esvaziarCarrinhoNaApi = createServerFn({ method: "POST" }).handler(async () => {
  const id = clienteLogado();
  await chamarApi<void>(rotaDoCarrinho(id), { method: "DELETE", sessao: "cliente" });
});

/* ------------------------------------------------------------- frete e cupom */

/**
 * Opções de entrega para o CEP e as peças (público: a página do produto e o carrinho calculam antes do
 * login). Vão só os ids e as quantidades: o preço e a embalagem de cada produto vêm do banco da API.
 */
export const freteDaApi = createServerFn({ method: "POST" })
  .validator((e: unknown) => {
    const c = campos(e);
    const cep = String(c["cep"] ?? "").replace(/\D/g, "");
    if (cep.length !== 8) throw new ErroDaApi(400, "CEP inválido.");
    const lista = c["pecas"];
    if (!Array.isArray(lista) || lista.length === 0 || lista.length > 30)
      throw new ErroDaApi(400, "Peças inválidas para o frete.");
    const itens = lista.map((p) => {
      const peca = campos(p);
      const produtoId = peca["productId"];
      const varianteId = peca["variantId"];
      const quantidade = Number(peca["qty"]);
      if (typeof produtoId !== "string" || !UUID.test(produtoId))
        throw new ErroDaApi(400, "Peças inválidas para o frete.");
      if (!Number.isInteger(quantidade) || quantidade < 1 || quantidade > 99)
        throw new ErroDaApi(400, "Quantidade inválida.");
      return {
        produtoId,
        varianteId:
          typeof varianteId === "string" && UUID.test(varianteId) ? varianteId : undefined,
        quantidade,
      };
    });
    return { cep, itens };
  })
  .handler(async ({ data }): Promise<ShippingOption[]> => {
    const opcoes = await chamarApi<
      {
        id: string;
        nome: string;
        transportadora: string;
        preco: number | string;
        prazoDias: number;
      }[]
    >("/api/v1/frete", { method: "POST", body: data });
    return opcoes.map((o) => ({
      id: o.id,
      label: o.nome,
      carrier: o.transportadora || undefined,
      days: `até ${o.prazoDias} dias úteis`,
      price: Number(o.preco),
    }));
  });

/** O cliente confere o cupom (erros contam no limite de 5 por 15 minutos da API). */
export const cupomNaApi = createServerFn({ method: "GET" })
  .validator((e: unknown) => {
    if (typeof e !== "string" || !e.trim() || e.length > 30)
      throw new ErroDaApi(400, "Cupom inválido.");
    return e.trim();
  })
  .handler(async ({ data }) => {
    clienteLogado();
    try {
      return cupomDaApi(
        await chamarApi(`/api/v1/coupons/validar?codigo=${encodeURIComponent(data)}`, {
          sessao: "cliente",
        }),
      );
    } catch (erro) {
      // inexistente: a tela mostra "Cupom inválido."; vencido (422) e bloqueio (429) seguem com a mensagem da API
      if (erro instanceof ErroDaApi && erro.status === 404) return null;
      throw erro;
    }
  });

/* -------------------------------------------------------------------- pedido */

/**
 * Pede à API a página de pagamento do pedido (POST /orders/{id}/payment). Com o Mercado Pago, a resposta traz a
 * página onde o cliente paga (checkoutUrl); sem ele (aprovação simulada), o pagamento já sai aprovado e não há
 * página. Só segue para endereços https do Mercado Pago: um endereço estranho na resposta não vira um
 * redirecionamento para fora da loja.
 */
async function pagarNaApi(pedidoId: string, pagamento: "pix" | "card", total: number | string) {
  const resposta = await chamarApi<{ checkoutUrl?: string | null } | null>(
    `/api/v1/orders/${pedidoId}/payment`,
    {
      method: "POST",
      sessao: "cliente",
      body: { metodo: pagamento === "pix" ? "PIX" : "CARTAO_CREDITO", valor: Number(total) },
    },
  );
  return paginaDoMercadoPago(resposta?.checkoutUrl);
}

/**
 * Fecha o pedido com o carrinho da API: usa o endereço salvo (addressId; o checkout salva antes o
 * endereço digitado, para não duplicá-lo se o pedido for recusado), cria o pedido (com o frete e o cupom) e
 * pede o pagamento. Com o Mercado Pago, devolve a página onde o cliente paga; se ela não abrir agora, o pedido
 * já existe e a página dele oferece pagar de novo (até o fim do prazo).
 */
export const finalizarPedidoNaApi = createServerFn({ method: "POST" })
  .validator((e: unknown) => {
    const c = campos(e);
    const frete = c["frete"];
    if (typeof frete !== "string" || !/^[A-Za-z0-9_-]{1,20}$/.test(frete))
      throw new ErroDaApi(400, "Escolha o frete.");
    // o preço que o cliente viu: a API só confere (recusa se o refeito for outro)
    const freteValor = c["freteValor"];
    if (typeof freteValor !== "number" || !Number.isFinite(freteValor) || freteValor < 0)
      throw new ErroDaApi(400, "Calcule o frete de novo.");
    const pagamento = c["pagamento"];
    if (pagamento !== "pix" && pagamento !== "card")
      throw new ErroDaApi(400, "Escolha o pagamento.");
    const cupom = c["cupom"];
    if (cupom !== undefined && (typeof cupom !== "string" || cupom.length > 30))
      throw new ErroDaApi(400, "Cupom inválido.");
    // o CPF de quem recebe (a etiqueta exige); a API confere os dígitos e guarda na conta
    const cpf = c["cpf"];
    if (typeof cpf !== "string" || !/^\d{11}$/.test(cpf))
      throw new ErroDaApi(400, "Informe o CPF de quem recebe.");
    const addressId = c["addressId"];
    if (typeof addressId !== "string" || !UUID.test(addressId))
      throw new ErroDaApi(400, "Escolha o endereço de entrega.");
    return {
      frete,
      freteValor: Math.round(freteValor * 100) / 100,
      pagamento: pagamento as "pix" | "card",
      cupom: cupom || undefined,
      cpf,
      addressId,
    };
  })
  .handler(async ({ data }) => {
    const id = clienteLogado();
    const pedido = await chamarApi<{ id: string; total: number | string; status: string }>(
      `/api/v1/customers/${id}/orders`,
      {
        method: "POST",
        sessao: "cliente",
        body: {
          addressId: data.addressId,
          frete: data.frete,
          freteValor: data.freteValor,
          codigoCupom: data.cupom,
          cpf: data.cpf,
        },
      },
    );
    // total zero (cupom cobriu tudo): o pedido já nasce pago, sem pagamento a registrar
    if (pedido.status !== "AGUARDANDO_PAGAMENTO") return { orderId: pedido.id, checkoutUrl: "" };
    try {
      return {
        orderId: pedido.id,
        checkoutUrl: await pagarNaApi(pedido.id, data.pagamento, pedido.total),
      };
    } catch {
      // o pedido já existe (e o carrinho foi esvaziado): a página dele mostra o botão de pagar
      return { orderId: pedido.id, checkoutUrl: "" };
    }
  });

/**
 * Paga um pedido que aguarda pagamento (a página do pedido, depois de fechar a do Mercado Pago ou para trocar
 * Pix por cartão). O total vem do pedido na API, não do navegador.
 */
export const pagarPedidoNaApi = createServerFn({ method: "POST" })
  .validator((e: unknown) => {
    const c = campos(e);
    const pagamento = c["pagamento"];
    if (pagamento !== "pix" && pagamento !== "card")
      throw new ErroDaApi(400, "Escolha o pagamento.");
    return { orderId: uuid(c["orderId"]), pagamento: pagamento as "pix" | "card" };
  })
  .handler(async ({ data }) => {
    clienteLogado();
    const pedido = await chamarApi<{ total: number | string; status: string }>(
      `/api/v1/orders/${data.orderId}`,
      { sessao: "cliente" },
    );
    if (pedido.status !== "AGUARDANDO_PAGAMENTO")
      throw new ErroDaApi(422, "Este pedido não está aguardando pagamento.");
    return { checkoutUrl: await pagarNaApi(data.orderId, data.pagamento, pedido.total) };
  });

/**
 * Na volta da página do Mercado Pago: a API confere lá se o pedido foi pago, sem esperar o aviso dele
 * (POST /orders/{id}/payment/conferir), e devolve o pedido atualizado.
 */
export const conferirPagamentoNaApi = createServerFn({ method: "POST" })
  .validator(uuid)
  .handler(async ({ data }) => {
    clienteLogado();
    return pedidoDaApi(
      await chamarApi<PedidoDaApi>(`/api/v1/orders/${data}/payment/conferir`, {
        method: "POST",
        sessao: "cliente",
      }),
    );
  });
