package com.leonycosta.packapi.order.shipment;

import com.leonycosta.packapi.enums.OrderStatus;
import com.leonycosta.packapi.enums.ShipmentStatus;
import com.leonycosta.packapi.exception.BusinessException;
import com.leonycosta.packapi.exception.ResourceNotFoundException;
import com.leonycosta.packapi.order.order.Order;
import com.leonycosta.packapi.order.order.OrderRepository;
import com.leonycosta.packapi.order.order.OrderService;
import com.leonycosta.packapi.order.frete.FreteService;
import com.leonycosta.packapi.order.shipment.etiqueta.EmissorDeEtiqueta;
import com.leonycosta.packapi.order.shipment.etiqueta.PedidoDaEtiqueta;
import com.leonycosta.packapi.order.shipment.etiqueta.SituacaoDaEtiqueta;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ShipmentService {

    private static final Logger LOG = LoggerFactory.getLogger(ShipmentService.class);

    private final ShipmentRepository shipmentRepository;
    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final EmissorDeEtiqueta emissor;

    public ShipmentService(ShipmentRepository shipmentRepository,
                           OrderRepository orderRepository,
                           @Lazy OrderService orderService,
                           EmissorDeEtiqueta emissor) {
        this.shipmentRepository = shipmentRepository;
        this.orderRepository = orderRepository;
        this.orderService = orderService;
        this.emissor = emissor;
    }

    public ShipmentResponse findByOrder(UUID orderId) {
        return toResponse(findByOrderOrThrow(orderId));
    }

    @Transactional
    public ShipmentResponse create(UUID orderId, ShipmentRequest request) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido", orderId));

        if (shipmentRepository.findByOrderId(orderId).isPresent()) {
            throw new BusinessException("Este pedido já possui um envio registrado");
        }
        if (order.getStatus() != OrderStatus.PAGO) {
            throw new BusinessException("Só é possível enviar pedidos pagos (status atual: " + order.getStatus() + ")");
        }

        Shipment shipment = new Shipment();
        shipment.setOrder(order);
        shipment.setTransportadora(request.getTransportadora());
        shipment.setCodigoRastreio(request.getCodigoRastreio());
        shipment.setStatus(ShipmentStatus.PREPARANDO);

        orderService.mudarStatus(orderId, OrderStatus.EM_SEPARACAO);

        return toResponse(shipmentRepository.save(shipment));
    }

    // Compra a etiqueta no Melhor Envio, no serviço que o cliente escolheu, e cria o envio com ela: o pedido vai
    // para EM_SEPARACAO, como no envio registrado à mão. O rastreio e o status seguem sozinhos (RastreioDasEtiquetas)
    @Transactional
    public ShipmentResponse gerarEtiqueta(UUID orderId) {
        // travado: um segundo clique espera este terminar e encontra o envio já criado
        Order order = orderRepository.travar(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido", orderId));
        if (shipmentRepository.findByOrderId(orderId).isPresent()) {
            throw new BusinessException("Este pedido já possui um envio registrado");
        }
        if (order.getStatus() != OrderStatus.PAGO) {
            throw new BusinessException("Só é possível enviar pedidos pagos (status atual: " + order.getStatus() + ")");
        }
        if (order.getClienteCpf() == null) {
            throw new BusinessException("O pedido não tem o CPF de quem recebe, que a etiqueta exige. "
                    + "Compre a etiqueta no site do Melhor Envio e registre o envio com o rastreio");
        }
        if (order.getFreteTipo() == null) {
            throw new BusinessException("O pedido não tem o frete escolhido. "
                    + "Compre a etiqueta no site do Melhor Envio e registre o envio com o rastreio");
        }

        List<String> ids = emissor.comprar(paraAEtiqueta(order));
        // se a gravação falhar depois daqui, a etiqueta já está paga: o log guarda os ids para achar no Melhor Envio
        LOG.info("Etiquetas {} compradas no Melhor Envio para o pedido {}", ids, orderId);

        Shipment shipment = new Shipment();
        shipment.setOrder(order);
        shipment.setTransportadora(order.getFreteTransportadora() == null || order.getFreteTransportadora().isBlank()
                ? order.getFreteTipo() : order.getFreteTransportadora() + " " + order.getFreteTipo());
        shipment.setEtiquetaIds(String.join(",", ids));
        shipment.setStatus(ShipmentStatus.PREPARANDO);
        shipment = shipmentRepository.save(shipment);

        orderService.mudarStatus(orderId, OrderStatus.EM_SEPARACAO);
        return toResponse(shipment);
    }

    // O link do PDF das etiquetas do envio, para imprimir
    public String linkDaEtiqueta(UUID shipmentId) {
        Shipment shipment = shipmentRepository.findById(shipmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Envio", shipmentId));
        if (shipment.etiquetas().isEmpty()) {
            throw new BusinessException("Este envio não tem etiqueta comprada pelo painel");
        }
        return emissor.linkParaImprimir(shipment.etiquetas());
    }

    // Confere agora, no Melhor Envio, o rastreio do envio (o painel chama ao abrir o pedido)
    @Transactional
    public ShipmentResponse conferirRastreio(UUID shipmentId) {
        Shipment shipment = shipmentRepository.findById(shipmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Envio", shipmentId));
        atualizarPeloRastreio(shipment);
        return toResponse(shipment);
    }

    // Traz do Melhor Envio o código de rastreio e a situação das etiquetas. Postada (a primeira, se forem várias) →
    // DESPACHADO; todas entregues → ENTREGUE. Problema na entrega fica para a equipe resolver à mão
    @Transactional
    public void atualizarPeloRastreio(Shipment shipment) {
        List<String> ids = shipment.etiquetas();
        if (ids.isEmpty() || shipment.getOrder().getStatus() == OrderStatus.CANCELADO
                || (shipment.getStatus() != ShipmentStatus.PREPARANDO && shipment.getStatus() != ShipmentStatus.DESPACHADO)) {
            return;
        }
        List<SituacaoDaEtiqueta> situacoes = emissor.situacao(ids);
        if (situacoes.isEmpty()) return;

        String rastreios = situacoes.stream()
                .map(s -> s.rastreio())
                .filter(r -> r != null)
                .distinct()
                .collect(Collectors.joining(", "));
        if (!rastreios.isEmpty() && rastreios.length() <= 255 && !rastreios.equals(shipment.getCodigoRastreio())) {
            shipment.setCodigoRastreio(rastreios);
            shipmentRepository.save(shipment);
        }
        if (shipment.getStatus() == ShipmentStatus.PREPARANDO && situacoes.stream().anyMatch(s -> s.postada())) {
            updateStatus(shipment.getId(), ShipmentStatus.DESPACHADO);
        }
        boolean todasEntregues = situacoes.size() == ids.size() && situacoes.stream().allMatch(s -> s.entregue());
        if (shipment.getStatus() == ShipmentStatus.DESPACHADO && todasEntregues) {
            updateStatus(shipment.getId(), ShipmentStatus.ENTREGUE);
        }
    }

    // O pedido como a etiqueta precisa: quem recebe (o endereço e o CPF guardados na compra) e as peças, com a
    // embalagem de cada produto
    private static PedidoDaEtiqueta paraAEtiqueta(Order order) {
        var cliente = order.getCustomer();
        var destinatario = new PedidoDaEtiqueta.Pessoa(cliente.getNome(), order.getClienteCpf(), cliente.getTelefone(),
                cliente.getEmail(), order.getEnderecoCep().replaceAll("[^0-9]", ""), order.getEnderecoRua(),
                order.getEnderecoNumero(), order.getEnderecoComplemento(), order.getEnderecoBairro(),
                order.getEnderecoCidade(), order.getEnderecoEstado());
        List<PedidoDaEtiqueta.Peca> pecas = order.getItens().stream()
                .map(item -> new PedidoDaEtiqueta.Peca(item.getId().toString(),
                        item.getProdutoNome() != null ? item.getProdutoNome() : item.getVariant().getProduct().getNome(),
                        FreteService.item(item.getVariant().getProduct(), item.getPrecoUnit(), item.getQuantidade())))
                .toList();
        return new PedidoDaEtiqueta(order.getId(), order.getFreteServico(), order.getFreteTipo(),
                order.getFreteTransportadora(), destinatario, pecas);
    }

    @Transactional
    public ShipmentResponse updateStatus(UUID shipmentId, ShipmentStatus status) {
        Shipment shipment = shipmentRepository.findById(shipmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Envio", shipmentId));
        if (!shipment.getStatus().podeMudarPara(status)) {
            throw new BusinessException(
                    "Não é possível mudar o envio de " + shipment.getStatus() + " para " + status);
        }
        shipment.setStatus(status);
        if (status == ShipmentStatus.ENTREGUE) {
            shipment.setEntregueEm(LocalDateTime.now());
        }

        // Espelha status do envio no pedido (DEVOLVIDO devolve o estoque e estorna o pagamento)
        OrderStatus novoStatusPedido = switch (status) {
            case DESPACHADO -> OrderStatus.ENVIADO;
            case ENTREGUE   -> OrderStatus.ENTREGUE;
            case DEVOLVIDO  -> OrderStatus.DEVOLVIDO;
            case PREPARANDO -> throw new IllegalStateException("PREPARANDO nunca é destino de uma mudança");
        };
        orderService.mudarStatus(shipment.getOrder().getId(), novoStatusPedido);

        return toResponse(shipmentRepository.save(shipment));
    }

    public ShipmentResponse updateRastreio(UUID shipmentId, String codigoRastreio) {
        Shipment shipment = shipmentRepository.findById(shipmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Envio", shipmentId));
        shipment.setCodigoRastreio(codigoRastreio);
        return toResponse(shipmentRepository.save(shipment));
    }

    private Shipment findByOrderOrThrow(UUID orderId) {
        return shipmentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Envio do pedido", orderId));
    }

    private ShipmentResponse toResponse(Shipment s) {
        return new ShipmentResponse(s.getId(), s.getTransportadora(), s.getCodigoRastreio(), s.getStatus(),
                !s.etiquetas().isEmpty());
    }
}
