package com.leonycosta.packapi.order.shipment;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface ShipmentRepository extends JpaRepository<Shipment, UUID> {
    Optional<Shipment> findByOrderId(UUID orderId);
    Optional<Shipment> findByCodigoRastreio(String codigoRastreio);

    // os envios com etiqueta do Melhor Envio ainda a caminho (o RastreioDasEtiquetas confere cada um), sem os de
    // pedidos cancelados (a etiqueta foi cancelada junto)
    @org.springframework.data.jpa.repository.Query("""
            SELECT s.id FROM Shipment s
            WHERE s.etiquetaIds IS NOT NULL AND s.status IN :status AND s.order.status <> :cancelado
            """)
    java.util.List<UUID> idsComEtiquetaACaminho(java.util.Collection<com.leonycosta.packapi.enums.ShipmentStatus> status,
                                                 com.leonycosta.packapi.enums.OrderStatus cancelado);
}