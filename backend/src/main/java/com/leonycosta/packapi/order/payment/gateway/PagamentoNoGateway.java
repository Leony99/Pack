package com.leonycosta.packapi.order.payment.gateway;

import com.leonycosta.packapi.enums.PaymentMetodo;
import com.leonycosta.packapi.enums.PaymentStatus;

import java.math.BigDecimal;
import java.util.UUID;

// Um pagamento como o gateway o vê, já traduzido para a Pack.
//   pedidoId: o pedido a que ele pertence (a referência que a API mandou ao criar o link); null se não for da Pack;
//   status: PENDENTE (Pix gerado, cartão em análise), APROVADO, RECUSADO (recusado ou cancelado: o cliente pode
//           tentar de novo) ou ESTORNADO (dinheiro devolvido); null para situações que a Pack não trata;
//   metodo: como foi pago (null se o gateway usou um meio que a Pack não conhece).
public record PagamentoNoGateway(String id, UUID pedidoId, PaymentStatus status, BigDecimal valor, String moeda,
                                 PaymentMetodo metodo) {
}
