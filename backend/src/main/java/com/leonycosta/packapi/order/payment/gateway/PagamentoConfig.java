package com.leonycosta.packapi.order.payment.gateway;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// Com app.pagamento.mercado-pago.token (a variável MERCADO_PAGO_TOKEN), o cliente paga no Mercado Pago, e o aviso
// dele (webhook) marca o pedido como pago. Sem o token (desenvolvimento, testes), nenhum dinheiro passa pela API: o
// pagamento segue a aprovação simulada (app.pagamento.aprovacao-simulada) ou a da equipe. Como o FreteConfig e o
// EmailConfig: a mesma API, com ou sem a chave.
@Configuration
public class PagamentoConfig {

    @Bean
    GatewayDePagamento gatewayDePagamento(@Value("${app.pagamento.mercado-pago.token:}") String token,
                                          @Value("${app.pagamento.mercado-pago.url}") String url,
                                          @Value("${app.site.url}") String siteUrl) {
        if (token.isBlank()) {
            LoggerFactory.getLogger(PagamentoConfig.class)
                    .warn("Sem MERCADO_PAGO_TOKEN: nenhum pagamento passa pelo Mercado Pago");
            return new SemGateway();
        }
        return new MercadoPago(url, token, siteUrl);
    }

    // Sem o segredo, todo aviso é recusado (não há como conferir a assinatura). O pedido não fica perdido: o
    // cancelamento por prazo pergunta ao Mercado Pago, antes de cancelar, se algum pagamento foi aprovado
    @Bean
    AssinaturaDoMercadoPago assinaturaDoMercadoPago(@Value("${app.pagamento.mercado-pago.webhook-segredo:}") String segredo,
                                                    GatewayDePagamento gateway) {
        if (segredo.isBlank() && gateway.ativo()) {
            LoggerFactory.getLogger(PagamentoConfig.class)
                    .warn("Sem MERCADO_PAGO_WEBHOOK_SEGREDO: os avisos do Mercado Pago são recusados");
        }
        return new AssinaturaDoMercadoPago(segredo);
    }
}
