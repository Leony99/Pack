import { createFileRoute, Link, notFound } from "@tanstack/react-router";
import { useEffect, useState } from "react";
import { queryOptions, useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { Check, ArrowRight, Clock, X } from "lucide-react";
import { checkPayment, getOrder, USA_API } from "@/lib/api";
import { money } from "@/lib/checkout";
import { pageHead } from "@/lib/metadata";
import { PageLayout } from "@/components/layout/PageLayout";
import { NotFoundPage, RouteError } from "@/components/layout/RouteBoundary";
import { Button } from "@/components/ui/button";
import { PagarPedido } from "@/components/order/PagarPedido";
/** Depois de voltar do Mercado Pago, a confirmação do pagamento chega por aviso e pode levar alguns segundos. */
const CONFERIR_A_CADA_MS = 5000;
const CONFERIR_POR_MS = 3 * 60 * 1000;
const orderQuery = (id: string) =>
  queryOptions({
    queryKey: ["order", id],
    queryFn: async () => {
      const order = await getOrder(id);
      if (!order) throw notFound();
      return order;
    },
    staleTime: Infinity,
  });
export const Route = createFileRoute("/pedido/$id")({
  head: () =>
    pageHead("Confirmação do pedido", "Confira os itens, entrega e resumo do seu pedido PACK.", {
      robots: "noindex",
    }),
  loader: ({ context, params }) => context.queryClient.ensureQueryData(orderQuery(params.id)),
  errorComponent: RouteError,
  notFoundComponent: NotFoundPage,
  component: Confirmation,
});
function Confirmation() {
  const { id } = Route.useParams();
  const queryClient = useQueryClient();
  const [abertaEm] = useState(() => Date.now());
  // aguardando pagamento: confere de tempos em tempos (o aviso do Mercado Pago chega depois da volta)
  const { data: order } = useSuspenseQuery({
    ...orderQuery(id),
    refetchInterval: (q) =>
      q.state.data?.awaitingPayment && Date.now() - abertaEm < CONFERIR_POR_MS
        ? CONFERIR_A_CADA_MS
        : false,
  });
  const aguardando = Boolean(order.awaitingPayment);
  // ao abrir (a volta do Mercado Pago), confere lá uma vez se o pagamento entrou, sem esperar o aviso
  useEffect(() => {
    if (!USA_API || !aguardando) return;
    checkPayment(id)
      .then((atualizado) => queryClient.setQueryData(["order", id], atualizado))
      .catch(() => {});
    // só ao abrir a página de cada pedido
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);
  const cancelado = order.status === "Cancelado";
  const Icone = aguardando ? Clock : cancelado ? X : Check;
  return (
    <PageLayout
      title={
        aguardando ? "AGUARDANDO PAGAMENTO." : cancelado ? "PEDIDO CANCELADO." : "PEDIDO RECEBIDO."
      }
      eyebrow="CONFIRMAÇÃO"
    >
      <div className="mb-10 flex items-start gap-4">
        <span className="flex h-10 w-10 shrink-0 items-center justify-center bg-destaque text-destaque-foreground">
          <Icone className="h-6 w-6" />
        </span>
        <div>
          <p className="text-sm">Obrigado, {order.customer.name}.</p>
          <p className="mt-2 text-xs text-muted-foreground">
            {order.id} · {order.status}
          </p>
          <p className="mt-3 text-sm text-muted-foreground">
            {!USA_API
              ? "Esta confirmação é uma simulação. Nenhuma cobrança, envio ou e-mail foi realizado."
              : aguardando
                ? "Seu pedido está reservado. Já pagou? A confirmação pode levar alguns segundos e aparece aqui."
                : cancelado
                  ? "Este pedido foi cancelado. Se ele já estava pago, o valor é devolvido pelo Mercado Pago."
                  : "Pagamento aprovado. Acompanhe o pedido em Minha conta."}
          </p>
        </div>
      </div>
      {USA_API && aguardando && (
        <div className="mb-10">
          <PagarPedido
            order={order}
            onPago={() => void queryClient.invalidateQueries({ queryKey: ["order", id] })}
          />
        </div>
      )}
      <div className="grid gap-12 lg:grid-cols-[1fr_360px]">
        <section className="border-t border-border pt-6">
          <h2 className="text-2xl">SUAS PEÇAS</h2>
          <ul className="divide-y divide-border">
            {order.items.map((item) => (
              <li key={item.id + item.size} className="flex items-center gap-4 py-6">
                <img
                  src={item.image}
                  alt={item.name}
                  className="h-24 w-20 object-cover grayscale"
                />
                <div className="min-w-0 flex-1">
                  <p className="text-sm">{item.name}</p>
                  <p className="mt-2 text-xs text-muted-foreground">
                    Tam. {item.size} / Qtd. {item.qty}
                  </p>
                </div>
                <p className="text-sm">{money(item.price * item.qty)}</p>
              </li>
            ))}
          </ul>
        </section>
        <aside className="border-t border-border pt-6">
          <h2 className="text-2xl">RESUMO DO PEDIDO</h2>
          <dl className="mt-6 space-y-4 text-sm">
            <div className="flex justify-between">
              <dt>Subtotal</dt>
              <dd>{money(order.subtotal)}</dd>
            </div>
            <div className="flex justify-between">
              <dt>Desconto</dt>
              <dd>− {money(order.discount)}</dd>
            </div>
            <div className="flex justify-between">
              <dt>{order.shipping.label}</dt>
              <dd>{money(order.shipping.price)}</dd>
            </div>
            <div className="flex justify-between border-t border-border pt-4 font-medium">
              <dt>Total</dt>
              <dd>{money(order.total)}</dd>
            </div>
          </dl>
          <h3 className="mt-8 text-xl">ENTREGA</h3>
          <p className="mt-3 text-sm leading-relaxed">
            {order.address.street}, {order.address.number}
            {order.address.complement && ` · ${order.address.complement}`}
            <br />
            {order.address.neighborhood} · {order.address.city}/{order.address.state}
            <br />
            CEP {order.address.cep}
          </p>
          <p className="mt-3 text-xs text-muted-foreground">
            {USA_API ? "Prazo" : "Prazo simulado"}: {order.shipping.days}
          </p>
          <h3 className="mt-6 text-xl">PAGAMENTO</h3>
          <p className="mt-3 text-sm">
            {order.paymentLabel ??
              `${order.payment === "pix" ? "Pix" : "Cartão de crédito"} — não processado`}
          </p>
        </aside>
      </div>
      <Button asChild className="mt-10 h-12">
        <Link to="/catalogo">
          CONTINUAR EXPLORANDO <ArrowRight />
        </Link>
      </Button>
    </PageLayout>
  );
}
