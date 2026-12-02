package com.leonycosta.packapi.order.payment;

import com.leonycosta.packapi.enums.OrderStatus;
import com.leonycosta.packapi.enums.PaymentMetodo;
import com.leonycosta.packapi.enums.PaymentStatus;
import com.leonycosta.packapi.exception.BusinessException;
import com.leonycosta.packapi.exception.ResourceNotFoundException;
import com.leonycosta.packapi.order.order.Order;
import com.leonycosta.packapi.order.order.OrderRepository;
import com.leonycosta.packapi.order.order.OrderService;
import com.leonycosta.packapi.order.payment.gateway.GatewayDePagamento;
import com.leonycosta.packapi.order.payment.gateway.PagamentoNoGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
public class PaymentService {

    private static final Logger LOG = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final GatewayDePagamento gateway;

    // Sem gateway (sem MERCADO_PAGO_TOKEN): com true, o pagamento que o cliente registra (Pix, cartão) já nasce
    // aprovado e o pedido vira PAGO na hora, sem cobrança. O método OUTRO, que a equipe usa para pagamentos
    // recebidos por fora, continua pendente até a aprovação no painel. Com o Mercado Pago, a opção não vale
    private final boolean aprovacaoSimulada;

    // Minutos que o cliente tem para pagar, contados da criação do pedido (ver PrazoDePagamento)
    private final int prazoMinutos;

    public PaymentService(PaymentRepository paymentRepository,
                          OrderRepository orderRepository,
                          @Lazy OrderService orderService,
                          GatewayDePagamento gateway,
                          @Value("${app.pagamento.aprovacao-simulada:false}") boolean aprovacaoSimulada,
                          @Value("${app.pagamento.prazo-minutos:30}") int prazoMinutos) {
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
        this.orderService = orderService;
        this.gateway = gateway;
        this.aprovacaoSimulada = aprovacaoSimulada;
        this.prazoMinutos = prazoMinutos;
    }

    public PaymentResponse findByOrder(UUID orderId) {
        return toResponse(findByOrderOrThrow(orderId));
    }

    // Até quando o pedido pode ser pago
    public LocalDateTime venceEm(Order order) {
        return order.getCriadoEm().plusMinutes(prazoMinutos);
    }

    // POST /orders/{id}/payment. Três caminhos:
    //   - OUTRO: a equipe registra um pagamento recebido por fora; fica pendente até a aprovação no painel;
    //   - com o Mercado Pago: o pagamento fica PENDENTE e a resposta traz a página onde o cliente paga (checkoutUrl).
    //     Pode ser pedido de novo enquanto não for pago (o cliente fechou a página, quer trocar Pix por cartão);
    //   - sem gateway: como antes, com a aprovação simulada ou a da equipe.
    @Transactional
    public PaymentResponse create(UUID orderId, PaymentRequest request) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido", orderId));
        Payment existente = paymentRepository.findByOrderId(orderId).orElse(null);
        boolean peloGateway = gateway.ativo() && request.getMetodo() != PaymentMetodo.OUTRO;
        boolean novaTentativa = peloGateway && existente != null && existente.getMetodo() != PaymentMetodo.OUTRO
                && existente.getStatus() == PaymentStatus.PENDENTE;

        if (existente != null && !novaTentativa) {
            throw new BusinessException("Este pedido já possui um pagamento registrado");
        }
        if (order.getStatus() != OrderStatus.AGUARDANDO_PAGAMENTO) {
            throw new BusinessException("O pedido não está aguardando pagamento (status: " + order.getStatus() + ")");
        }
        if (request.getValor().compareTo(order.getTotal()) != 0) {
            throw new BusinessException("O valor do pagamento (" + request.getValor()
                    + ") é diferente do total do pedido (" + order.getTotal() + ")");
        }

        if (peloGateway) {
            if (request.getMetodo() != PaymentMetodo.PIX && request.getMetodo() != PaymentMetodo.CARTAO_CREDITO
                    && request.getMetodo() != PaymentMetodo.CARTAO_DEBITO) {
                throw new BusinessException("Pague com Pix ou cartão");
            }
            LocalDateTime vence = venceEm(order);
            if (!LocalDateTime.now().isBefore(vence)) {
                throw new BusinessException("O prazo para pagar este pedido acabou. Faça o pedido de novo");
            }
            Payment payment = existente != null ? existente : novo(order, request);
            payment.setMetodo(request.getMetodo());
            payment = paymentRepository.save(payment);
            String link = gateway.linkDePagamento(order, request.getMetodo(), vence);
            PaymentResponse resposta = toResponse(payment);
            resposta.setCheckoutUrl(link);
            return resposta;
        }

        // O pedido só vira PAGO quando o pagamento for APROVADO, em updateStatus()
        Payment payment = paymentRepository.save(novo(order, request));
        if (aprovacaoSimulada && !gateway.ativo() && request.getMetodo() != PaymentMetodo.OUTRO) {
            return updateStatus(payment.getId(), PaymentStatus.APROVADO);
        }
        return toResponse(payment);
    }

    private static Payment novo(Order order, PaymentRequest request) {
        Payment payment = new Payment();
        payment.setOrder(order);
        payment.setMetodo(request.getMetodo());
        payment.setStatus(PaymentStatus.PENDENTE);
        payment.setValor(request.getValor());
        return payment;
    }

    // PATCH /payments/{id}/status, pela equipe. Com o Mercado Pago, só vale para os pagamentos recebidos por fora
    // (OUTRO): os outros mudam pelo aviso do Mercado Pago, que é quem sabe se o dinheiro entrou
    @Transactional
    public PaymentResponse updateStatus(UUID paymentId, PaymentStatus status) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento", paymentId));
        if (payment.getGatewayId() != null || (gateway.ativo() && payment.getMetodo() != PaymentMetodo.OUTRO)) {
            throw new BusinessException("O status deste pagamento vem do Mercado Pago. Para devolver o dinheiro, "
                    + "cancele o pedido");
        }
        return toResponse(mudar(payment, status));
    }

    private Payment mudar(Payment payment, PaymentStatus status) {
        if (!payment.getStatus().podeMudarPara(status)) {
            throw new BusinessException(
                    "Não é possível mudar o pagamento de " + payment.getStatus() + " para " + status);
        }
        payment.setStatus(status);

        // Espelha status do pagamento no pedido
        OrderStatus novoStatusPedido = switch (status) {
            case APROVADO  -> OrderStatus.PAGO;
            case RECUSADO  -> OrderStatus.CANCELADO;
            case ESTORNADO -> OrderStatus.CANCELADO;
            default        -> null;
        };
        if (novoStatusPedido != null) {
            orderService.mudarStatus(payment.getOrder().getId(), novoStatusPedido);
        }
        return paymentRepository.save(payment);
    }

    // O que o Mercado Pago diz de um pagamento (consultado pela API, depois de um aviso ou no fim do prazo) vira o
    // pagamento e o status do pedido. Pode chegar repetido e fora de ordem: cada caso confere o estado atual.
    //   APROVADO: confere o valor e marca o pedido como PAGO. Se o pedido já não espera pagamento (cancelado no
    //             prazo, ou pago por outra tentativa), devolve o dinheiro;
    //   PENDENTE: guarda o id e o método (ex.: o Pix gerado), para cancelá-lo se o pedido for cancelado;
    //   RECUSADO: nada muda: o cliente pode tentar de novo até o fim do prazo;
    //   ESTORNADO (devolvido pelo painel do Mercado Pago): estorna aqui também e cancela o pedido, se ainda dá.
    @Transactional
    public void sincronizar(PagamentoNoGateway p) {
        if (p.pedidoId() == null || p.status() == null) return;
        Order order = orderRepository.findById(p.pedidoId()).orElse(null);
        if (order == null) {
            LOG.warn("Mercado Pago: pagamento {} de um pedido que não existe", p.id());
            return;
        }
        Payment payment = order.getPayment();
        boolean esteMesmo = payment != null && p.id().equals(payment.getGatewayId());

        switch (p.status()) {
            case APROVADO -> {
                if (esteMesmo && payment != null && payment.getStatus() != PaymentStatus.PENDENTE) return; // aviso repetido
                if (p.valor() == null || p.valor().compareTo(order.getTotal()) != 0 || !"BRL".equals(p.moeda())) {
                    LOG.error("Mercado Pago: pagamento {} aprovado com {} {}, mas o pedido {} é de BRL {}. "
                            + "Não marcado como pago: confira no painel", p.id(), p.moeda(), p.valor(),
                            order.getId(), order.getTotal());
                    return;
                }
                if (order.getStatus() != OrderStatus.AGUARDANDO_PAGAMENTO
                        || (payment != null && payment.getStatus() != PaymentStatus.PENDENTE)) {
                    LOG.warn("Mercado Pago: pagamento {} aprovado com o pedido {} em {}: o dinheiro é devolvido",
                            p.id(), order.getId(), order.getStatus());
                    gateway.estornar(p.id());
                    return;
                }
                if (payment == null) {
                    payment = new Payment();
                    payment.setOrder(order);
                    payment.setStatus(PaymentStatus.PENDENTE);
                    order.setPayment(payment);
                }
                payment.setGatewayId(p.id());
                payment.setValor(p.valor());
                if (p.metodo() != null) payment.setMetodo(p.metodo());
                if (payment.getMetodo() == null) payment.setMetodo(PaymentMetodo.PIX);
                mudar(paymentRepository.save(payment), PaymentStatus.APROVADO);
            }
            case PENDENTE -> {
                if (payment == null || payment.getStatus() != PaymentStatus.PENDENTE
                        || payment.getMetodo() == PaymentMetodo.OUTRO) return;
                payment.setGatewayId(p.id());
                if (p.metodo() != null) payment.setMetodo(p.metodo());
                paymentRepository.save(payment);
            }
            case RECUSADO -> {
                // o cliente pode tentar de novo na mesma página até o fim do prazo
            }
            case ESTORNADO -> {
                if (!esteMesmo || payment == null || payment.getStatus() != PaymentStatus.APROVADO) return;
                payment.setStatus(PaymentStatus.ESTORNADO);
                paymentRepository.save(payment);
                if (order.getStatus().podeMudarPara(OrderStatus.CANCELADO)) {
                    orderService.mudarStatus(order.getId(), OrderStatus.CANCELADO);
                } else {
                    LOG.warn("Mercado Pago: pagamento {} estornado com o pedido {} já {}: confira no painel",
                            p.id(), order.getId(), order.getStatus());
                }
            }
        }
    }

    // POST /orders/{id}/payment/conferir: o cliente voltou da página do Mercado Pago e a API pergunta lá como estão
    // os pagamentos do pedido, sem esperar o aviso (que pode demorar, e não chega a uma API rodando no computador).
    // Se o Mercado Pago não responder, o pedido fica como está: o aviso ou o cancelamento por prazo resolvem depois
    @Transactional
    public void conferir(UUID orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido", orderId));
        if (!gateway.ativo() || order.getStatus() != OrderStatus.AGUARDANDO_PAGAMENTO) return;
        try {
            for (PagamentoNoGateway p : gateway.doPedido(orderId)) {
                if (p.status() == PaymentStatus.APROVADO || p.status() == PaymentStatus.PENDENTE) sincronizar(p);
                if (order.getStatus() != OrderStatus.AGUARDANDO_PAGAMENTO) return;
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            LOG.warn("Mercado Pago não respondeu à conferência do pedido {}: {}", orderId, e.getMessage());
        }
    }

    private Payment findByOrderOrThrow(UUID orderId) {
        return paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento do pedido", orderId));
    }

    private PaymentResponse toResponse(Payment p) {
        return new PaymentResponse(p.getId(), p.getMetodo(), p.getStatus(), p.getValor());
    }
}
