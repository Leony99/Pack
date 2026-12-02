package com.leonycosta.packapi.order.payment;

import com.leonycosta.packapi.enums.OrderStatus;
import com.leonycosta.packapi.enums.PaymentMetodo;
import com.leonycosta.packapi.enums.PaymentStatus;
import com.leonycosta.packapi.order.order.Order;
import com.leonycosta.packapi.order.order.OrderRepository;
import com.leonycosta.packapi.order.order.OrderService;
import com.leonycosta.packapi.order.payment.gateway.GatewayDePagamento;
import com.leonycosta.packapi.order.payment.gateway.PagamentoNoGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

// Pedido não pago no prazo é cancelado, e as peças voltam para a loja. Sem isso, quem gera um Pix e não paga
// seguraria o estoque para sempre (o checkout já baixa o estoque, para duas pessoas não comprarem a última peça).
//
// O prazo (app.pagamento.prazo-minutos) é o mesmo da página do Mercado Pago; o cancelamento espera mais uma folga
// (app.pagamento.folga-minutos), para o aviso de um pagamento feito no último minuto chegar antes. E, antes de
// cancelar, pergunta ao Mercado Pago se algum pagamento do pedido foi aprovado (o aviso pode ter se perdido).
//
// Quando roda: no começo das chamadas à API (ver PrazoNasChamadas), no máximo uma vez a cada intervalo. Não há
// tarefa agendada de propósito: no Cloud Run, a CPU só fica ligada durante as requisições, e uma tarefa que
// consultasse o banco a cada poucos minutos manteria o Neon acordado e gastaria a cota de horas dele. Assim, o banco
// só é consultado quando alguém já está usando a loja, e uma peça presa num pedido vencido volta antes de alguém
// ver o catálogo ou fechar uma compra.
//
// Pedidos com pagamento recebido por fora (OUTRO) ficam de fora: a equipe está cuidando deles.
@Component
public class PrazoDePagamento {

    private static final Logger LOG = LoggerFactory.getLogger(PrazoDePagamento.class);

    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final PaymentService paymentService;
    private final GatewayDePagamento gateway;
    private final TransactionTemplate transacao;
    private final int prazoMinutos;
    private final int folgaMinutos;
    private final long intervaloMs;
    private final AtomicLong ultimaVez = new AtomicLong(0);

    public PrazoDePagamento(OrderRepository orderRepository, OrderService orderService, PaymentService paymentService,
                            GatewayDePagamento gateway, TransactionTemplate transacao,
                            @Value("${app.pagamento.prazo-minutos:30}") int prazoMinutos,
                            @Value("${app.pagamento.folga-minutos:10}") int folgaMinutos,
                            @Value("${app.pagamento.intervalo-da-conferencia-segundos:120}") int intervaloSegundos) {
        this.orderRepository = orderRepository;
        this.orderService = orderService;
        this.paymentService = paymentService;
        this.gateway = gateway;
        this.transacao = transacao;
        this.prazoMinutos = prazoMinutos;
        this.folgaMinutos = folgaMinutos;
        this.intervaloMs = intervaloSegundos * 1000L;
    }

    // Chamado a cada requisição: só confere se já passou o intervalo desde a última vez (e uma de cada vez)
    public void talvezConferir() {
        long agora = System.currentTimeMillis();
        long ultima = ultimaVez.get();
        if (agora - ultima < intervaloMs || !ultimaVez.compareAndSet(ultima, agora)) return;
        try {
            cancelarVencidos();
        } catch (Exception e) {
            // nunca atrapalha a chamada de quem está usando a loja: tenta de novo no próximo intervalo
            LOG.warn("Conferência dos pedidos não pagos falhou: {}", e.getMessage());
        }
    }

    // Cancela os pedidos que aguardam pagamento além do prazo e da folga; devolve quantos cancelou
    public int cancelarVencidos() {
        LocalDateTime limite = LocalDateTime.now().minusMinutes(prazoMinutos + folgaMinutos);
        List<UUID> vencidos = orderRepository.idsAguardandoDesde(OrderStatus.AGUARDANDO_PAGAMENTO, limite);
        int cancelados = 0;
        for (UUID id : vencidos) {
            try {
                // cada pedido na própria transação: um que falhe não desfaz os outros
                if (Boolean.TRUE.equals(transacao.execute(t -> conferir(id)))) cancelados++;
            } catch (Exception e) {
                LOG.warn("Pedido {} não pago: não deu para conferir agora ({})", id, e.getMessage());
            }
        }
        return cancelados;
    }

    private boolean conferir(UUID id) {
        Order order = orderRepository.findById(id).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.AGUARDANDO_PAGAMENTO) return false;
        Payment payment = order.getPayment();
        if (payment != null && payment.getMetodo() == PaymentMetodo.OUTRO) return false;

        // o aviso de um pagamento aprovado pode ter se perdido: o Mercado Pago é quem sabe
        List<PagamentoNoGateway> noGateway = gateway.doPedido(id);
        for (PagamentoNoGateway p : noGateway) {
            if (p.status() == PaymentStatus.APROVADO) {
                paymentService.sincronizar(p);
                if (order.getStatus() != OrderStatus.AGUARDANDO_PAGAMENTO) return false;
            }
        }
        // o Pix gerado e não pago deixa de valer, para ninguém pagar um pedido cancelado
        for (PagamentoNoGateway p : noGateway) {
            if (p.status() == PaymentStatus.PENDENTE) gateway.cancelar(p.id());
        }
        LOG.info("Pedido {} não foi pago em {} min: cancelado, e as peças voltam para a loja", id, prazoMinutos);
        orderService.mudarStatus(id, OrderStatus.CANCELADO);
        return true;
    }
}
