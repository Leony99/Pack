package com.leonycosta.packapi.order.payment.gateway;

import com.leonycosta.packapi.enums.PaymentMetodo;
import com.leonycosta.packapi.order.order.Order;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// Sem MERCADO_PAGO_TOKEN: nenhum dinheiro passa pela API. O pagamento fica com a aprovação simulada (o cliente paga
// e já sai aprovado) ou com a da equipe, como antes do gateway.
public class SemGateway implements GatewayDePagamento {

    @Override
    public boolean ativo() {
        return false;
    }

    @Override
    public String linkDePagamento(Order pedido, PaymentMetodo metodo, LocalDateTime venceEm) {
        return null;
    }

    @Override
    public Optional<PagamentoNoGateway> consultar(String id) {
        return Optional.empty();
    }

    @Override
    public List<PagamentoNoGateway> doPedido(UUID pedidoId) {
        return List.of();
    }

    @Override
    public void estornar(String id) {
        // sem gateway, não há dinheiro a devolver por aqui
    }

    @Override
    public void cancelar(String id) {
        // nada a cancelar
    }
}
