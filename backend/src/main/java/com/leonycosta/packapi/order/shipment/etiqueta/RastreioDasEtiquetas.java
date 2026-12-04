package com.leonycosta.packapi.order.shipment.etiqueta;

import com.leonycosta.packapi.enums.OrderStatus;
import com.leonycosta.packapi.enums.ShipmentStatus;
import com.leonycosta.packapi.order.shipment.ShipmentRepository;
import com.leonycosta.packapi.order.shipment.ShipmentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

// Acompanha sozinho os envios com etiqueta do Melhor Envio: quando a transportadora recebe o pacote, o envio vira
// DESPACHADO com o código de rastreio (e o cliente recebe o e-mail); quando entrega, ENTREGUE.
//
// Como o PrazoDePagamento: roda no começo das chamadas à API (ver PrazoNasChamadas), no máximo uma vez a cada
// intervalo (app.etiqueta.intervalo-do-rastreio-minutos), sem tarefa agendada, para não manter o Neon acordado.
// O painel também confere um envio na hora, ao abrir o pedido.
@Component
public class RastreioDasEtiquetas {

    private static final Logger LOG = LoggerFactory.getLogger(RastreioDasEtiquetas.class);

    private final ShipmentRepository shipmentRepository;
    private final ShipmentService shipmentService;
    private final EmissorDeEtiqueta emissor;
    private final TransactionTemplate transacao;
    private final long intervaloMs;
    private final AtomicLong ultimaVez = new AtomicLong(0);

    public RastreioDasEtiquetas(ShipmentRepository shipmentRepository, ShipmentService shipmentService,
                                EmissorDeEtiqueta emissor, TransactionTemplate transacao,
                                @Value("${app.etiqueta.intervalo-do-rastreio-minutos:30}") int intervaloMinutos) {
        this.shipmentRepository = shipmentRepository;
        this.shipmentService = shipmentService;
        this.emissor = emissor;
        this.transacao = transacao;
        this.intervaloMs = intervaloMinutos * 60_000L;
    }

    // Chamado a cada requisição: só confere se o Melhor Envio está ligado e já passou o intervalo (uma de cada vez)
    public void talvezConferir() {
        if (!emissor.ativo()) return;
        long agora = System.currentTimeMillis();
        long ultima = ultimaVez.get();
        if (agora - ultima < intervaloMs || !ultimaVez.compareAndSet(ultima, agora)) return;
        try {
            conferirTodos();
        } catch (Exception e) {
            // nunca atrapalha a chamada de quem está usando a loja: tenta de novo no próximo intervalo
            LOG.warn("Conferência do rastreio das etiquetas falhou: {}", e.getMessage());
        }
    }

    public void conferirTodos() {
        List<UUID> ids = shipmentRepository.idsComEtiquetaACaminho(
                List.of(ShipmentStatus.PREPARANDO, ShipmentStatus.DESPACHADO), OrderStatus.CANCELADO);
        for (UUID id : ids) {
            try {
                // cada envio na própria transação: um que falhe não desfaz os outros
                transacao.executeWithoutResult(t -> shipmentRepository.findById(id)
                        .ifPresent(s -> shipmentService.atualizarPeloRastreio(s)));
            } catch (Exception e) {
                LOG.warn("Envio {}: rastreio não conferido agora ({})", id, e.getMessage());
            }
        }
    }
}
