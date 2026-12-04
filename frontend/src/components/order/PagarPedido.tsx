import { useState } from "react";
import { ArrowRight } from "lucide-react";
import { Button } from "@/components/ui/button";
import { payOrder } from "@/lib/api";
import type { Order } from "@/data/types";

/** A hora em que o prazo para pagar acaba ("15:42"), no horário de Brasília (o mesmo no servidor e no navegador). */
function horaLimite(order: Order): string {
  if (!order.payUntil) return "";
  const data = new Date(order.payUntil);
  if (Number.isNaN(data.getTime())) return "";
  return data.toLocaleTimeString("pt-BR", {
    hour: "2-digit",
    minute: "2-digit",
    timeZone: "America/Sao_Paulo",
  });
}

/**
 * Pagar um pedido que aguarda pagamento: abre a página do Mercado Pago com Pix ou cartão. Aparece na
 * confirmação e no pedido da conta (o cliente fechou a página de pagamento, ou quer trocar Pix por
 * cartão). Sem o Mercado Pago na API, o pagamento sai aprovado na hora e onPago recarrega o pedido.
 */
export function PagarPedido({ order, onPago }: { order: Order; onPago: () => void }) {
  const [enviando, setEnviando] = useState<"pix" | "card" | null>(null);
  const [erro, setErro] = useState("");
  const hora = horaLimite(order);

  async function pagar(metodo: "pix" | "card") {
    setEnviando(metodo);
    setErro("");
    try {
      const { checkoutUrl } = await payOrder(order.id, metodo);
      if (checkoutUrl) {
        window.location.assign(checkoutUrl);
        return;
      }
      onPago();
    } catch (err) {
      setErro(err instanceof Error ? err.message : "Não foi possível abrir o pagamento.");
    }
    setEnviando(null);
  }

  return (
    <div className="border-t border-border pt-6">
      <h3 className="text-xl">PAGAMENTO</h3>
      <p className="mt-3 text-sm text-muted-foreground">
        {hora
          ? `Pague até as ${hora}. Depois disso, o pedido é cancelado e as peças voltam para a loja.`
          : "Pague para confirmar o pedido."}{" "}
        O pagamento é feito no Mercado Pago.
      </p>
      <div className="mt-4 flex flex-wrap gap-3">
        <Button disabled={enviando !== null} onClick={() => void pagar("pix")}>
          {enviando === "pix" ? "ABRINDO..." : "PAGAR COM PIX"} <ArrowRight />
        </Button>
        <Button variant="outline" disabled={enviando !== null} onClick={() => void pagar("card")}>
          {enviando === "card" ? "ABRINDO..." : "PAGAR COM CARTÃO"}
        </Button>
      </div>
      {erro && (
        <p role="alert" className="mt-3 text-sm">
          {erro}
        </p>
      )}
    </div>
  );
}
