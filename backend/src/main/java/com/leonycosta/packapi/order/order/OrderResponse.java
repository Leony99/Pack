package com.leonycosta.packapi.order.order;

import com.leonycosta.packapi.order.coupon.CouponResponse;
import com.leonycosta.packapi.customer.customer.CustomerResponse;
import com.leonycosta.packapi.enums.OrderStatus;
import com.leonycosta.packapi.order.order_item.OrderItemResponse;
import com.leonycosta.packapi.order.payment.PaymentResponse;
import com.leonycosta.packapi.order.shipment.ShipmentResponse;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class OrderResponse {
    private UUID id;
    private CustomerResponse customer;
    private OrderStatus status;
    private BigDecimal total;
    // o frete já está somado no total
    private String freteTipo;
    private String freteTransportadora;
    private BigDecimal fretePreco;
    private Integer fretePrazoDias;
    private LocalDateTime criadoEm;

    // Snapshot do endereço
    private String enderecoCep;
    private String enderecoRua;
    private String enderecoNumero;
    private String enderecoComplemento;
    private String enderecoBairro;
    private String enderecoCidade;
    private String enderecoEstado;

    private CouponResponse coupon;
    private List<OrderItemResponse> itens;
    private PaymentResponse payment;
    private ShipmentResponse shipment;
    // aguardando pagamento: até quando o cliente pode pagar (depois, o pedido é cancelado). Com o fuso, para o
    // site mostrar a hora certa (o criadoEm é a hora do servidor, sem fuso)
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private java.time.OffsetDateTime pagarAte;
}
