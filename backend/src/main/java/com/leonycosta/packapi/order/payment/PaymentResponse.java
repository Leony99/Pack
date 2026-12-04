package com.leonycosta.packapi.order.payment;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.leonycosta.packapi.enums.PaymentMetodo;
import com.leonycosta.packapi.enums.PaymentStatus;
import lombok.*;
import java.math.BigDecimal;
import java.util.UUID;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class PaymentResponse {
    private UUID id;
    private PaymentMetodo metodo;
    private PaymentStatus status;
    private BigDecimal valor;
    // com o Mercado Pago: a página onde o cliente paga (só na resposta de quem pede para pagar)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String checkoutUrl;

    public PaymentResponse(UUID id, PaymentMetodo metodo, PaymentStatus status, BigDecimal valor) {
        this(id, metodo, status, valor, null);
    }
}
