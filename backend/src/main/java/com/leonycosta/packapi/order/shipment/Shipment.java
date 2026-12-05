package com.leonycosta.packapi.order.shipment;

import com.leonycosta.packapi.enums.ShipmentStatus;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.UUID;

import com.leonycosta.packapi.order.order.Order;

@Entity
@Table(name = "shipments")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class Shipment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @OneToOne
    @JoinColumn(name = "order_id", nullable = false, unique = true)
    private Order order;

    @Column(nullable = false)
    private String transportadora;

    @Column(name = "codigo_rastreio")
    private String codigoRastreio;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ShipmentStatus status;

    // As etiquetas compradas pelo painel no Melhor Envio (uma por pacote), ids separados por vírgula. Vazio no envio
    // registrado à mão. Com elas, o rastreio e o status são acompanhados sozinhos (RastreioDasEtiquetas)
    @Column(name = "etiqueta_ids")
    private String etiquetaIds;

    // Quando o envio virou ENTREGUE: conta o prazo de troca de 30 dias (ExclusaoDeVariantes)
    @Column(name = "entregue_em")
    private LocalDateTime entregueEm;

    public java.util.List<String> etiquetas() {
        return etiquetaIds == null || etiquetaIds.isBlank() ? java.util.List.of() : java.util.List.of(etiquetaIds.split(","));
    }
}