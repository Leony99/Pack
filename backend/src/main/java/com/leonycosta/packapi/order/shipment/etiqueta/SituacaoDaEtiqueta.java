package com.leonycosta.packapi.order.shipment.etiqueta;

// Uma etiqueta no Melhor Envio. status: o dele (pending, released, generated, posted, delivered, canceled,
// undelivered...). rastreio: o código da transportadora, quando já existe
public record SituacaoDaEtiqueta(String id, String status, String rastreio) {

    public boolean postada() {
        return "posted".equals(status) || entregue();
    }

    public boolean entregue() {
        return "delivered".equals(status);
    }
}
