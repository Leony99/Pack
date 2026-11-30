package com.leonycosta.packapi.order.order;

import com.leonycosta.packapi.enums.OrderStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

// Evento publicado pelo OrderService quando um pedido nasce (checkout) ou muda de status. O EmailsDoPedido o recebe
// depois que a transação é gravada e avisa o cliente.
//
// Leva uma cópia dos dados (e não a entidade): depois da gravação, a entidade pode não estar mais ligada ao banco,
// e o e-mail não deve disparar consultas novas.
// novo = true no checkout ("recebemos o seu pedido"); false numa mudança de status.
public record PedidoMudou(UUID id, boolean novo, OrderStatus status, String clienteNome, String clienteEmail,
                          List<Item> itens, BigDecimal frete, BigDecimal total, String transportadora,
                          String codigoRastreio) {

    public record Item(String nome, int quantidade, BigDecimal precoUnit) {
    }

    static PedidoMudou de(Order order, boolean novo) {
        List<Item> itens = order.getItens().stream()
                .map(i -> new Item(i.getProdutoNome(), i.getQuantidade(), i.getPrecoUnit()))
                .toList();
        var envio = order.getShipment();
        return new PedidoMudou(order.getId(), novo, order.getStatus(), order.getCustomer().getNome(),
                order.getCustomer().getEmail(), itens, order.getFretePreco(), order.getTotal(),
                envio == null ? null : envio.getTransportadora(), envio == null ? null : envio.getCodigoRastreio());
    }
}
