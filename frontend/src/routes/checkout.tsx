import { useEffect, useState, type FormEvent } from "react";
import { createFileRoute, Link, useNavigate } from "@tanstack/react-router";
import { queryOptions, useQuery, useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { ArrowRight, LockKeyhole } from "lucide-react";
import { CartLines } from "@/components/cart/CartLines";
import { CouponField } from "@/components/cart/CouponField";
import { OrderSummary } from "@/components/cart/OrderSummary";
import { AddressSection } from "@/components/checkout/AddressSection";
import { DeliverySection } from "@/components/checkout/DeliverySection";
import { PaymentSection } from "@/components/checkout/PaymentSection";
import { PageLayout } from "@/components/layout/PageLayout";
import { NotFoundPage, RouteError } from "@/components/layout/RouteBoundary";
import { Button } from "@/components/ui/button";
import {
  createOrder,
  FRETE_MUDOU,
  getAddresses,
  getCpf,
  getPaymentMethods,
  quoteShipping,
  saveAddress,
  USA_API,
} from "@/lib/api";
import { useCart } from "@/lib/cart";
import { cpfValido, formatarCpf } from "@/lib/cpf";
import { pageHead } from "@/lib/metadata";
import { useSession } from "@/lib/session";
import type { CheckoutAddress, ShippingOption } from "@/data/types";

const paymentQuery = queryOptions({ queryKey: ["payment-methods"], queryFn: getPaymentMethods });

export const Route = createFileRoute("/checkout")({
  head: () => pageHead("Checkout", "Escolha endereço, entrega e pagamento para seu pedido PACK."),
  loader: ({ context }) => context.queryClient.ensureQueryData(paymentQuery),
  errorComponent: RouteError,
  notFoundComponent: NotFoundPage,
  component: Checkout,
});

/**
 * Checkout em três etapas (endereço, entrega e pagamento) com o resumo do pedido ao lado.
 * O frete calculado vale para o CEP e as peças daquele momento: se um dos dois mudar, as opções
 * somem e é preciso calcular de novo. Concluir cria o pedido e leva à confirmação.
 * Com a API, o checkout pede login (o carrinho e o pedido são do cliente), usa o endereço salvo
 * escolhido (ou salva o digitado) e pede o CPF de quem recebe (a etiqueta do envio exige; fica
 * guardado na conta e vem preenchido na próxima compra).
 */
function Checkout() {
  const { customer } = useSession();
  const savedAddresses = useQuery({
    queryKey: ["account", "addresses", customer?.id],
    queryFn: getAddresses,
    enabled: !!customer,
  });
  const cpfSalvo = useQuery({
    queryKey: ["account", "cpf", customer?.id],
    queryFn: getCpf,
    enabled: USA_API && !!customer,
  });
  const [cpf, setCpf] = useState("");
  useEffect(() => {
    if (cpfSalvo.data && !cpf) setCpf(formatarCpf(cpfSalvo.data));
  }, [cpfSalvo.data]); // eslint-disable-line react-hooks/exhaustive-deps
  const { data: methods } = useSuspenseQuery(paymentQuery);
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { cart, cartCount, cartTotal, coupon, clearCart } = useCart();
  const [address, setAddress] = useState<CheckoutAddress>({
    name: customer?.name ?? "",
    email: customer?.email ?? "",
    cep: "",
    street: "",
    number: "",
    complement: "",
    neighborhood: "",
    city: "",
    state: "",
  });
  // a sessão pode chegar depois da primeira renderização: nome e e-mail vêm da conta assim que ela
  // carrega (sem isso, os dois ficam vazios, e o navegador barra o "concluir" lá no topo do formulário)
  useEffect(() => {
    if (!customer) return;
    setAddress((a) => ({
      ...a,
      name: a.name || customer.name,
      email: a.email || customer.email,
    }));
  }, [customer?.id]); // eslint-disable-line react-hooks/exhaustive-deps
  // o endereço salvo escolhido (com a API, o pedido usa o id dele); editar um campo volta para "novo"
  const [addressId, setAddressId] = useState<string | undefined>();
  const [delivery, setDelivery] = useState<ShippingOption[]>([]);
  const [quoteKey, setQuoteKey] = useState("");
  const [selected, setSelected] = useState("");
  const [payment, setPayment] = useState<"pix" | "card">("pix");
  const [busy, setBusy] = useState(false);
  const [quoting, setQuoting] = useState(false);
  const [error, setError] = useState("");

  // com a API, começa pelo endereço principal do cliente
  useEffect(() => {
    const principal = savedAddresses.data?.find((a) => a.primary);
    if (USA_API && principal && !addressId && !address.cep) {
      setAddress(principal);
      setAddressId(principal.id);
    }
  }, [savedAddresses.data]); // eslint-disable-line react-hooks/exhaustive-deps

  // o frete calculado só vale para este CEP e estas peças (o peso muda o preço)
  const pecas = cart.map((i) => ({
    productId: i.id,
    variantId: i.variantId,
    qty: i.qty,
    price: i.price,
  }));
  const currentKey = `${address.cep}:${pecas.map((p) => `${p.productId}/${p.variantId ?? ""}x${p.qty}`).join(",")}:${cartTotal}`;
  const freshDelivery = quoteKey === currentKey ? delivery : [];
  const shipping = freshDelivery.find((o) => o.id === selected);

  // manterEscolha: depois de "O frete mudou", as opções vêm com o preço novo e a escolha continua
  async function quote(manterEscolha = false) {
    setQuoting(true);
    setError("");
    const key = currentKey;
    try {
      setDelivery(await quoteShipping(address.cep, pecas));
      if (!manterEscolha) setSelected("");
      setQuoteKey(key);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Não foi possível calcular.");
    } finally {
      setQuoting(false);
    }
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!shipping) {
      setError("Calcule o frete e selecione uma opção de entrega.");
      return;
    }
    if (USA_API && !cpfValido(cpf)) {
      setError("Informe um CPF válido: a transportadora pede o documento de quem recebe.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      // com a API, o endereço digitado é salvo na conta antes do pedido, numa chamada própria: se o
      // pedido for recusado (frete que mudou, estoque), ele já aparece como salvo e escolhido, e a
      // próxima tentativa usa o mesmo endereço, sem salvar de novo
      let enderecoId = addressId;
      if (USA_API && !enderecoId) {
        const salvo = await saveAddress({ ...address, id: "", label: "", primary: false });
        enderecoId = salvo.id;
        setAddressId(salvo.id);
        await queryClient.invalidateQueries({ queryKey: ["account", "addresses"] });
      }
      const result = await createOrder({
        items: cart.map((i) => ({ productId: i.id, size: i.size, qty: i.qty })),
        couponCode: coupon?.code,
        address,
        addressId: enderecoId,
        cpf: USA_API ? cpf : undefined,
        shipping: shipping.id,
        shippingPrice: shipping.price,
        payment,
      });
      // com a API real, o pagamento acontece na página do provedor
      if (result.checkoutUrl) {
        window.location.assign(result.checkoutUrl);
        return;
      }
      await navigate({ to: "/pedido/$id", params: { id: result.orderId } });
      await clearCart();
    } catch (err) {
      const mensagem = err instanceof Error ? err.message : "Não foi possível concluir o pedido.";
      // o frete mudou desde o cálculo: mostra as opções com o preço novo, para o cliente conferir
      if (mensagem.startsWith(FRETE_MUDOU)) await quote(true);
      setError(mensagem);
    } finally {
      setBusy(false);
    }
  }

  if (USA_API && !customer)
    return (
      <PageLayout title="CHECKOUT" eyebrow="CARRINHO / CHECKOUT">
        <p className="text-sm text-muted-foreground">
          Entre na sua conta para finalizar a compra. As peças do carrinho continuam com você.
        </p>
        <Button asChild className="mt-6">
          <Link to="/login" search={{ voltar: "/checkout" }}>
            ENTRAR PARA FINALIZAR <ArrowRight />
          </Link>
        </Button>
      </PageLayout>
    );

  if (!cartCount)
    return (
      <PageLayout title="CHECKOUT" eyebrow="CHECKOUT">
        <p className="text-sm text-muted-foreground">Seu carrinho está vazio.</p>
        <Button asChild className="mt-6">
          <Link to="/catalogo">
            ESCOLHER PEÇAS <ArrowRight />
          </Link>
        </Button>
      </PageLayout>
    );

  return (
    <PageLayout title="CHECKOUT" eyebrow="CARRINHO / CHECKOUT">
      <p className="mb-8 flex items-center gap-2 border-y border-border py-4 text-xs">
        <LockKeyhole className="h-4 w-4" />{" "}
        {USA_API
          ? "PAGAMENTO SEGURO PELO MERCADO PAGO, COM PIX OU CARTÃO"
          : "AMBIENTE DEMONSTRATIVO — SEM COBRANÇA"}
      </p>
      <form
        onSubmit={submit}
        // o navegador barra o envio com um balão no campo inválido, que pode estar longe do botão:
        // repete o aviso ao lado do botão, com o nome do campo
        onInvalidCapture={(e) => {
          // o primeiro campo inválido, o mesmo em que o navegador mostra o balão
          const campo = (e.currentTarget.querySelector(":invalid") ?? e.target) as HTMLInputElement;
          const rotulo =
            campo.type === "checkbox"
              ? "os termos de uso"
              : (campo.closest("label")?.querySelector("span")?.textContent ?? "um campo");
          setError(
            `Confira ${campo.type === "checkbox" ? "" : "o campo "}${rotulo}: ${campo.validationMessage}`,
          );
        }}
        className="grid gap-12 lg:grid-cols-[1fr_400px]"
      >
        <div>
          <AddressSection
            address={address}
            onChange={(key, valor) => {
              setAddress((a) => ({ ...a, [key]: valor }));
              setAddressId(undefined);
            }}
            saved={savedAddresses.data}
            savedId={addressId}
            onUseSaved={(salvo) => {
              setAddress(salvo);
              setAddressId(salvo.id);
              setSelected("");
            }}
          />
          {USA_API && (
            // mesmo visual e grade dos campos do endereço, logo abaixo deles
            <section className="mt-5 mb-10 grid gap-5 sm:grid-cols-2">
              <label>
                <span className="mb-2 block text-xs">CPF de quem recebe</span>
                <input
                  name="cpf"
                  inputMode="numeric"
                  autoComplete="off"
                  placeholder="000.000.000-00"
                  value={cpf}
                  required
                  onChange={(e) => setCpf(formatarCpf(e.target.value))}
                  className="h-12 w-full border border-input bg-background px-3 text-sm outline-none focus:border-foreground"
                />
              </label>
              <p className="text-xs text-muted-foreground sm:col-span-2 -mt-3">
                A transportadora pede o documento de quem recebe. Fica guardado na sua conta.
              </p>
            </section>
          )}
          <DeliverySection
            options={freshDelivery}
            selected={selected}
            onSelect={setSelected}
            onQuote={() => quote()}
            quoting={quoting}
          />
          <PaymentSection methods={methods} value={payment} onChange={setPayment} />
        </div>
        <aside className="border-t border-border pt-6">
          <h2 className="text-2xl">SEU PEDIDO ({cartCount})</h2>
          <CartLines editable={false} />
          <CouponField />
          <OrderSummary shipping={shipping?.price} />
          <label className="mt-6 flex items-start gap-3 text-xs leading-relaxed">
            <input type="checkbox" required className="mt-1 accent-foreground" />
            <span>
              Li os{" "}
              <Link to="/politicas/termos" className="underline">
                termos de uso
              </Link>
              {USA_API ? "." : " e entendo que esta compra é simulada."}
            </span>
          </label>
          {error && (
            <p role="alert" className="mt-4 text-sm">
              {error}
            </p>
          )}
          <Button
            type="submit"
            disabled={busy || quoting}
            className="mt-6 h-12 w-full font-semibold bg-destaque text-destaque-foreground hover:bg-destaque/90"
          >
            {busy ? "CONCLUINDO..." : USA_API ? "CONCLUIR PEDIDO" : "CONCLUIR PEDIDO SIMULADO"}
            <ArrowRight />
          </Button>
          <Link to="/carrinho" className="mt-4 block text-center text-xs underline">
            Voltar ao carrinho
          </Link>
        </aside>
      </form>
    </PageLayout>
  );
}
