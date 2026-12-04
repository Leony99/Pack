package com.leonycosta.packapi.order.payment.gateway;

import com.leonycosta.packapi.order.payment.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

// O aviso (webhook) do Mercado Pago: "o pagamento X mudou". Rota pública (quem chama é o Mercado Pago), protegida
// pela assinatura do aviso. O aviso não diz o que mudou de um jeito confiável: a API consulta o pagamento no Mercado
// Pago e só então atualiza o pedido (PaymentService.sincronizar).
//
// Respostas, que o Mercado Pago usa para decidir se manda de novo:
//   200: recebido (inclusive avisos de outros tipos e de pagamentos que não são da Pack: não adianta repetir);
//   401: assinatura inválida;  400: id inválido;  404: a API está sem o Mercado Pago;
//   502: o Mercado Pago não respondeu à consulta: ele manda o aviso de novo mais tarde.
@Tag(name = "Pagamentos", description = "O dono do pedido paga e consulta; mudar o status exige ORDER_MANAGE.")
@RestController
@RequiredArgsConstructor
public class AvisoDoMercadoPagoController {

    private static final Logger LOG = LoggerFactory.getLogger(AvisoDoMercadoPagoController.class);

    private final GatewayDePagamento gateway;
    private final AssinaturaDoMercadoPago assinatura;
    private final PaymentService paymentService;

    @Operation(summary = "Aviso do Mercado Pago de que um pagamento mudou (webhook, com assinatura)")
    @PostMapping("/api/v1/pagamentos/mercado-pago")
    public ResponseEntity<Void> receber(@RequestParam(name = "data.id", required = false) String dataId,
                                        @RequestParam(name = "type", required = false) String tipo,
                                        @RequestHeader(name = "x-signature", required = false) String cabecalho,
                                        @RequestHeader(name = "x-request-id", required = false) String requestId) {
        if (!gateway.ativo()) {
            return ResponseEntity.notFound().build();
        }
        if (dataId == null || !dataId.matches("[0-9]{1,20}")) {
            return ResponseEntity.badRequest().build();
        }
        if (!assinatura.valida(dataId, requestId, cabecalho)) {
            LOG.warn("Aviso do Mercado Pago com assinatura inválida (pagamento {})", dataId);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (!"payment".equals(tipo)) {
            return ResponseEntity.ok().build();
        }
        try {
            gateway.consultar(dataId).ifPresent(paymentService::sincronizar);
        } catch (Exception e) {
            LOG.warn("Aviso do Mercado Pago (pagamento {}) não processado: {}", dataId, e.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
        }
        return ResponseEntity.ok().build();
    }
}
