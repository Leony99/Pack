package com.leonycosta.packapi.order.payment.gateway;

import com.leonycosta.packapi.enums.PaymentMetodo;
import com.leonycosta.packapi.order.order.Order;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// Quem recebe o dinheiro de verdade. Com o token do Mercado Pago, o MercadoPago; sem ele (desenvolvimento, testes e
// enquanto a loja não abre), o SemGateway, e o pagamento segue a aprovação simulada ou a da equipe (ver PagamentoConfig).
//
// O gateway só informa: quem decide o que muda no pedido é o PaymentService.sincronizar, com o que o gateway
// responde quando a API pergunta (nunca com o que chega no aviso).
public interface GatewayDePagamento {

    // Há um gateway de verdade? Sem ele, o PaymentService usa a aprovação simulada ou a da equipe
    boolean ativo();

    // A página onde o cliente paga o pedido pelo método escolhido, aceita até venceEm
    String linkDePagamento(Order pedido, PaymentMetodo metodo, LocalDateTime venceEm);

    // O pagamento com este id no gateway (vazio se não existe)
    Optional<PagamentoNoGateway> consultar(String id);

    // Todos os pagamentos feitos para o pedido (o cancelamento por prazo confere se algum foi aprovado)
    List<PagamentoNoGateway> doPedido(UUID pedidoId);

    // Devolve o dinheiro de um pagamento aprovado. Falhou: lança BusinessException, e quem chamou desfaz o que fez
    void estornar(String id);

    // Cancela um pagamento ainda não pago (ex.: o Pix gerado de um pedido cancelado), para ninguém pagá-lo depois.
    // Sem garantia: se falhar, o pagamento que chegar depois é estornado pelo sincronizar
    void cancelar(String id);
}
