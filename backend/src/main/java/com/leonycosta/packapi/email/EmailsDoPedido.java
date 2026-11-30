package com.leonycosta.packapi.email;

import com.leonycosta.packapi.enums.OrderStatus;
import com.leonycosta.packapi.order.order.PedidoMudou;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

// Avisa o cliente por e-mail quando o pedido nasce e a cada mudança de status.
//
// AFTER_COMMIT: o e-mail só sai depois que o banco gravou. Se o checkout falhar no meio (estoque acabou, rollback),
// nenhum e-mail de "pedido recebido" sai. E um erro no envio não desfaz o pedido (o EnvioDeEmail nunca lança).
@Component
@RequiredArgsConstructor
public class EmailsDoPedido {

    private final EnvioDeEmail envio;
    private final ModelosDeEmail modelos;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void aoMudar(PedidoMudou pedido) {
        // aguardando pagamento só vale como "pedido recebido"; não há outra mudança que volte para ele
        if (!pedido.novo() && pedido.status() == OrderStatus.AGUARDANDO_PAGAMENTO) return;
        // cliente que apagou a conta: o e-mail virou "removido-<id>@removido.invalid" (CustomerService)
        if (pedido.clienteEmail() == null || pedido.clienteEmail().endsWith(".invalid")) return;
        envio.enviar(modelos.pedido(pedido));
    }
}
