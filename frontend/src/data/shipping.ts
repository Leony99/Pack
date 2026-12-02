/**
 * Frete da demonstração (sem a API). Com a API, as opções vêm de POST /api/v1/frete (Melhor Envio).
 * O valor de frete grátis vale nos dois modos: é a regra da API (FreteService.FRETE_GRATIS_A_PARTIR).
 */
import type { ShippingOption } from "./types";

/** Acima deste valor (R$) o frete padrão é grátis. */
export const freeShippingFrom = 200;

export const shippingOptions: ShippingOption[] = [
  { id: "1", label: "PAC", carrier: "Correios", days: "5–8 dias úteis", price: 24.9 },
  { id: "2", label: "SEDEX", carrier: "Correios", days: "2–4 dias úteis", price: 39.9 },
  { id: "expressa", label: "Expressa", days: "1 dia útil", price: 59.9 },
];

/** Opções que NÃO entram na regra de frete grátis. */
export const paidOnlyOptions = ["Expressa"];
