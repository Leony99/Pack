package com.leonycosta.packapi.order.order;

import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Pageable;
import com.leonycosta.packapi.auth.LimiteDeTentativas;
import com.leonycosta.packapi.config.Pagina;
import com.leonycosta.packapi.customer.address.Address;
import com.leonycosta.packapi.customer.address.AddressService;
import com.leonycosta.packapi.cart.cart.Cart;
import com.leonycosta.packapi.cart.cart.CartService;
import com.leonycosta.packapi.cart.cart_item.CartItem;
import com.leonycosta.packapi.order.coupon.Coupon;
import com.leonycosta.packapi.order.coupon.CouponResponse;
import com.leonycosta.packapi.order.coupon.CouponService;
import com.leonycosta.packapi.order.frete.FreteService;
import com.leonycosta.packapi.order.frete.ItemDoFrete;
import com.leonycosta.packapi.order.frete.OpcaoDeFrete;
import com.leonycosta.packapi.customer.customer.Cpf;
import com.leonycosta.packapi.customer.customer.Customer;
import com.leonycosta.packapi.customer.customer.CustomerResponse;
import com.leonycosta.packapi.customer.customer.CustomerService;
import com.leonycosta.packapi.enums.CouponTipo;
import com.leonycosta.packapi.enums.OrderStatus;
import com.leonycosta.packapi.enums.PaymentStatus;
import com.leonycosta.packapi.enums.ShipmentStatus;
import com.leonycosta.packapi.order.shipment.etiqueta.EmissorDeEtiqueta;
import com.leonycosta.packapi.order.payment.Payment;
import com.leonycosta.packapi.order.payment.gateway.GatewayDePagamento;
import com.leonycosta.packapi.exception.BusinessException;
import com.leonycosta.packapi.exception.ResourceNotFoundException;
import com.leonycosta.packapi.product.inventory.InventoryMovementService;
import com.leonycosta.packapi.order.order_item.OrderItem;
import com.leonycosta.packapi.order.order_item.OrderItemResponse;
import com.leonycosta.packapi.order.payment.PaymentResponse;
import com.leonycosta.packapi.product.product_variant.ProductVariant;
import com.leonycosta.packapi.order.shipment.ShipmentResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final CustomerService customerService;
    private final AddressService addressService;
    private final CartService cartService;
    private final CouponService couponService;
    private final InventoryMovementService inventoryService;
    private final LimiteDeTentativas limite;
    private final FreteService freteService;
    // o Mercado Pago (ou nenhum): cancelar um pedido pago devolve o dinheiro por ele
    private final GatewayDePagamento gateway;
    // o Melhor Envio (ou nenhum): cancelar um pedido com etiqueta cancela a etiqueta
    private final EmissorDeEtiqueta emissor;
    // minutos para pagar (o prazo que o pedido mostra ao cliente; ver PrazoDePagamento)
    @org.springframework.beans.factory.annotation.Value("${app.pagamento.prazo-minutos:30}")
    private int prazoMinutos;
    // avisa o EmailsDoPedido (pedido novo e cada mudança de status), que manda o e-mail depois da gravação
    private final org.springframework.context.ApplicationEventPublisher eventos;

    public Pagina<OrderResponse> findByCustomer(UUID customerId, int pagina, int tamanho) {
        Pageable pedido = Pagina.pedido(pagina, tamanho, Sort.by(Sort.Order.desc("criadoEm"), Sort.Order.asc("id")));
        return Pagina.de(orderRepository.findByCustomerId(customerId, pedido).map(this::toResponse));
    }

    // Todos os pedidos, o mais novo primeiro (o painel da equipe), com o filtro opcional de status
    public Pagina<OrderResponse> listar(OrderStatus status, int pagina, int tamanho) {
        Pageable pedido = Pagina.pedido(pagina, tamanho, Sort.by(Sort.Order.desc("criadoEm"), Sort.Order.asc("id")));
        var pagina_ = status == null ? orderRepository.findAll(pedido) : orderRepository.findByStatus(status, pedido);
        return Pagina.de(pagina_.map(this::toResponse));
    }

    public OrderResponse findById(UUID id) {
        return toResponse(findOrThrow(id));
    }

    @Transactional
    public OrderResponse checkout(UUID customerId, OrderRequest request) {
        // 1. Valida cliente e o CPF de quem recebe (a etiqueta do envio exige). O informado agora fica na conta
        Customer cliente = customerService.findEntityById(customerId);
        if (request.getCpf() != null && !request.getCpf().isBlank()) {
            cliente.setCpf(Cpf.numeros(request.getCpf()));
        }
        if (cliente.getCpf() == null) {
            throw new BusinessException("Informe o CPF de quem recebe: a transportadora pede o documento");
        }

        // 2. Busca carrinho e valida que não está vazio
        // (travado: um segundo checkout ao mesmo tempo espera este terminar e encontra o carrinho já vazio)
        Cart cart = cartService.travarCarrinho(customerId);
        if (cart.getItens().isEmpty()) {
            throw new BusinessException("O carrinho está vazio");
        }

        // 3. Valida endereço
        Address address = addressService.findEntityById(customerId, request.getAddressId());

        // 4. Valida estoque de todos os itens antes de alterar qualquer coisa
        for (CartItem cartItem : cart.getItens()) {
            ProductVariant variant = cartItem.getVariant();
            // Defesa extra: o carrinho já recusa, mas um item com quantidade zero ou negativa
            // "devolveria" estoque e baixaria o total do pedido
            if (cartItem.getQuantidade() <= 0) {
                throw new BusinessException("Quantidade inválida no carrinho para o SKU " + variant.getSku());
            }
            // desativado depois de ir para o carrinho: não está mais à venda
            if (!variant.getProduct().isAtivo()) {
                throw new BusinessException("O produto do SKU " + variant.getSku() + " não está mais disponível. "
                        + "Tire-o do carrinho para continuar");
            }
            if (variant.getQuant() < cartItem.getQuantidade()) {
                throw new BusinessException(
                        "Estoque insuficiente para o SKU " + variant.getSku()
                        + ". Disponível: " + variant.getQuant()
                        + ", no carrinho: " + cartItem.getQuantidade()
                );
            }
        }

        // 5. Calcula subtotal de cada item
        BigDecimal subtotalBruto = cart.getItens().stream()
                .map(item -> {
                    BigDecimal preco = item.getVariant().getPreco() != null
                            ? item.getVariant().getPreco()
                            : item.getVariant().getProduct().getPreco();
                    return preco.multiply(BigDecimal.valueOf(item.getQuantidade()));
                })
                .reduce(BigDecimal.ZERO, (a, b) -> a.add(b));

        // 6. Aplica cupom se informado
        Coupon coupon = null;
        BigDecimal total = subtotalBruto;
        if (request.getCodigoCupom() != null && !request.getCodigoCupom().isBlank()) {
            // 5 cupons errados bloqueiam o cliente por 15 min (contra quem tenta adivinhar códigos)
            limite.verificarCupom(customerId);
            try {
                coupon = couponService.findValidByCodigo(request.getCodigoCupom());
            } catch (ResourceNotFoundException | BusinessException e) {
                limite.cupomErrado(customerId);
                throw e;
            }
            total = aplicarDesconto(subtotalBruto, coupon);
        }

        // 7. Frete refeito para o CEP do endereço, com a embalagem de cada produto do carrinho (a opção mais barata
        // sai grátis pela soma dos produtos, antes do cupom). O cupom desconta só os produtos: o frete entra depois
        List<ItemDoFrete> pacote = cart.getItens().stream()
                .map(item -> FreteService.item(item.getVariant().getProduct(),
                        item.getVariant().getPreco() != null ? item.getVariant().getPreco()
                                : item.getVariant().getProduct().getPreco(),
                        item.getQuantidade()))
                .toList();
        OpcaoDeFrete frete = freteService.opcao(address.getCep(), pacote, request.getFrete(), request.getFreteValor());
        total = total.add(frete.preco());

        // 8. Cria o pedido com snapshot do endereço
        Order order = new Order();
        order.setFreteServico(frete.id());
        order.setFreteTipo(frete.nome());
        order.setFreteTransportadora(frete.transportadora());
        order.setFretePreco(frete.preco());
        order.setFretePrazoDias(frete.prazoDias());
        order.setCustomer(cliente);
        order.setClienteCpf(cliente.getCpf());
        order.setCoupon(coupon);
        order.setTotal(total.setScale(2, RoundingMode.HALF_UP));
        // Total zero (um cupom cobriu tudo): não há o que receber, e um pagamento exige no mínimo R$ 0,01.
        // Sem isso o pedido ficava parado em AGUARDANDO_PAGAMENTO para sempre.
        order.setStatus(order.getTotal().signum() == 0 ? OrderStatus.PAGO : OrderStatus.AGUARDANDO_PAGAMENTO);
        order.setEnderecoCep(address.getCep());
        order.setEnderecoRua(address.getRua());
        order.setEnderecoNumero(address.getNumero());
        order.setEnderecoComplemento(address.getComplemento());
        order.setEnderecoBairro(address.getBairro());
        order.setEnderecoCidade(address.getCidade());
        order.setEnderecoEstado(address.getEstado());
        order.setCriadoEm(LocalDateTime.now());
        order.setItens(new ArrayList<>());
        order = orderRepository.save(order);

        // 8. Cria OrderItems com snapshot de SKU e preço, decrementa estoque.
        // Em ordem de id da variante: cada baixa trava a linha da variante, e se dois checkouts travassem
        // as mesmas variantes em ordens diferentes, um ficaria esperando o outro para sempre (deadlock).
        List<CartItem> itensEmOrdem = cart.getItens().stream()
                .sorted(Comparator.comparing(item -> item.getVariant().getId()))
                .toList();
        for (CartItem cartItem : itensEmOrdem) {
            ProductVariant variant = cartItem.getVariant();
            BigDecimal precoUnit = variant.getPreco() != null
                    ? variant.getPreco()
                    : variant.getProduct().getPreco();

            OrderItem orderItem = new OrderItem();
            orderItem.setOrder(order);
            orderItem.setVariant(variant);
            orderItem.setVariantSku(variant.getSku()); // snapshot
            orderItem.setProdutoNome(variant.getProduct().getNome()); // snapshot
            orderItem.setQuantidade(cartItem.getQuantidade());
            orderItem.setPrecoUnit(precoUnit);           // snapshot
            order.getItens().add(orderItem);

            // Decrementa estoque e registra movimento
            inventoryService.registerSaida(variant, cartItem.getQuantidade(),
                    "Pedido " + order.getId());
        }
        order = orderRepository.save(order);

        // 9. Limpa o carrinho
        cartService.clear(customerId);

        // 10. O e-mail de "pedido recebido" (sai só depois da gravação: ver EmailsDoPedido)
        eventos.publishEvent(PedidoMudou.de(order, true));

        return toResponse(order);
    }

    // Mudança pelo funcionário (PATCH /orders/{id}/status): só CANCELADO.
    // Os outros status vêm de um registro que prova a mudança: PAGO da aprovação do pagamento
    // (quanto e como foi recebido) e EM_SEPARACAO, ENVIADO, ENTREGUE e DEVOLVIDO do envio (transportadora e rastreio).
    @Transactional
    public OrderResponse updateStatus(UUID id, OrderStatus status) {
        if (status == OrderStatus.PAGO) {
            throw new BusinessException("O pedido só fica PAGO pela aprovação do pagamento. Recebeu por fora? "
                    + "Registre o pagamento com o método OUTRO e aprove-o");
        }
        if (status != OrderStatus.CANCELADO) {
            throw new BusinessException("O status " + status + " vem do envio do pedido: "
                    + "crie o envio e mude o status dele");
        }
        return toResponse(orderRepository.save(aplicarStatus(findOrThrow(id), status)));
    }

    // O cliente cancela o próprio pedido (POST /orders/{id}/cancelar; a segurança confere que o pedido é dele).
    // Só antes de a loja começar a separar: aguardando pagamento ou pago. Em separação, o pacote já está sendo
    // montado e o caminho é o atendimento. O estoque volta e o pagamento é acertado, como no cancelamento da equipe
    @Transactional
    public OrderResponse cancelarPeloCliente(UUID id) {
        Order order = findOrThrow(id);
        if (order.getStatus() != OrderStatus.AGUARDANDO_PAGAMENTO && order.getStatus() != OrderStatus.PAGO) {
            throw new BusinessException("Este pedido já está em separação ou a caminho e não pode mais ser "
                    + "cancelado por aqui. Fale com o atendimento");
        }
        return toResponse(orderRepository.save(aplicarStatus(order, OrderStatus.CANCELADO)));
    }

    // Mudança vinda do pagamento ou do envio (PaymentService e ShipmentService), que já cuidam do próprio status
    @Transactional
    public void mudarStatus(UUID id, OrderStatus status) {
        orderRepository.save(aplicarStatus(findOrThrow(id), status));
    }

    // Confere se o fluxo permite a mudança. Cancelado ou devolvido, o produto volta para o estoque
    // e o pagamento é acertado: já recebido → estornado; ainda não recebido → recusado (não pode mais ser aprovado).
    // Pago pelo Mercado Pago, o dinheiro é devolvido por ele antes de tudo: se o estorno falhar, nada muda e o erro
    // aparece para quem cancelou. O Pix gerado e não pago é cancelado lá, para ninguém pagá-lo depois
    private Order aplicarStatus(Order order, OrderStatus status) {
        if (!order.getStatus().podeMudarPara(status)) {
            throw new BusinessException(
                    "Não é possível mudar o pedido de " + order.getStatus() + " para " + status);
        }
        if (status == OrderStatus.CANCELADO && order.getShipment() != null
                && order.getShipment().getStatus() == ShipmentStatus.PREPARANDO
                && !order.getShipment().etiquetas().isEmpty()) {
            // a etiqueta comprada e não postada é cancelada antes de tudo, e o valor volta para a carteira do
            // Melhor Envio. Se não der (já foi postada), nada muda e o erro aparece para quem cancelou
            emissor.cancelar(order.getShipment().etiquetas());
        }
        if (status == OrderStatus.CANCELADO || status == OrderStatus.DEVOLVIDO) {
            Payment payment = order.getPayment();
            if (payment != null && payment.getStatus() == PaymentStatus.APROVADO) {
                if (payment.getGatewayId() != null) gateway.estornar(payment.getGatewayId());
                payment.setStatus(PaymentStatus.ESTORNADO);
            } else if (payment != null && payment.getStatus() == PaymentStatus.PENDENTE) {
                if (payment.getGatewayId() != null) gateway.cancelar(payment.getGatewayId());
                payment.setStatus(PaymentStatus.RECUSADO);
            }
            String motivo = (status == OrderStatus.CANCELADO ? "Cancelamento" : "Devolução") + " do pedido ";
            // mesma ordem do checkout, para as travas de estoque não se cruzarem
            List<OrderItem> itensEmOrdem = order.getItens().stream()
                    .sorted(Comparator.comparing(item -> item.getVariant().getId()))
                    .toList();
            for (OrderItem item : itensEmOrdem) {
                inventoryService.registerDevolucao(item.getVariant(), item.getQuantidade(),
                        motivo + order.getId());
            }
        }
        order.setStatus(status);
        // toda mudança de status passa por aqui: o e-mail ao cliente sai depois da gravação (EmailsDoPedido)
        eventos.publishEvent(PedidoMudou.de(order, false));
        return order;
    }

    private BigDecimal aplicarDesconto(BigDecimal subtotal, Coupon coupon) {
        if (coupon.getTipo() == CouponTipo.PERCENTUAL) {
            BigDecimal fator = BigDecimal.ONE.subtract(
                    coupon.getDesconto().divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP));
            return subtotal.multiply(fator);
        } else { // FIXO
            BigDecimal resultado = subtotal.subtract(coupon.getDesconto());
            return resultado.compareTo(BigDecimal.ZERO) > 0 ? resultado : BigDecimal.ZERO;
        }
    }

    private Order findOrThrow(UUID id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido", id));
    }

    // A foto de menor ordem do produto (a capa), ou null se ele não tem fotos
    private static String fotoPrincipal(com.leonycosta.packapi.product.product.Product produto) {
        return produto.getImagens().stream()
                .min(Comparator.comparing(i -> i.getOrdem() == null ? Integer.MAX_VALUE : i.getOrdem()))
                .map(i -> i.getUrl())
                .orElse(null);
    }

    // O nome guardado na compra; nos itens antigos, sem ele, o nome atual do produto
    private static String nomeDoProduto(OrderItem item) {
        return item.getProdutoNome() != null ? item.getProdutoNome() : item.getVariant().getProduct().getNome();
    }

    private OrderResponse toResponse(Order o) {
        CustomerResponse customerResponse = new CustomerResponse(
                o.getCustomer().getId(), o.getCustomer().getNome(),
                o.getCustomer().getEmail(), o.getCustomer().getTelefone(), o.getCustomer().getCpf(),
                o.getCustomer().getCriadoEm()
        );

        CouponResponse couponResponse = o.getCoupon() == null ? null : new CouponResponse(
                o.getCoupon().getId(), o.getCoupon().getCodigo(),
                o.getCoupon().getDesconto(), o.getCoupon().getTipo(), o.getCoupon().getValidade()
        );

        List<OrderItemResponse> itens = o.getItens().stream()
                .map(item -> new OrderItemResponse(
                        item.getId(), item.getVariantSku(), item.getVariant().getProduct().getId(),
                        fotoPrincipal(item.getVariant().getProduct()),
                        item.getVariant().getSize().getLabel(), item.getVariant().getColor().getNome(),
                        nomeDoProduto(item), item.getVariant().getProduct().isAtivo(),
                        item.getQuantidade(),
                        item.getPrecoUnit(),
                        item.getPrecoUnit().multiply(BigDecimal.valueOf(item.getQuantidade()))
                ))
                .toList();

        PaymentResponse paymentResponse = o.getPayment() == null ? null : new PaymentResponse(
                o.getPayment().getId(), o.getPayment().getMetodo(),
                o.getPayment().getStatus(), o.getPayment().getValor()
        );

        ShipmentResponse shipmentResponse = o.getShipment() == null ? null : new ShipmentResponse(
                o.getShipment().getId(), o.getShipment().getTransportadora(),
                o.getShipment().getCodigoRastreio(), o.getShipment().getStatus(),
                !o.getShipment().etiquetas().isEmpty()
        );

        OrderResponse resposta = new OrderResponse(
                o.getId(), customerResponse, o.getStatus(), o.getTotal(),
                o.getFreteTipo(), o.getFreteTransportadora(), o.getFretePreco(), o.getFretePrazoDias(),
                o.getCriadoEm(),
                o.getEnderecoCep(), o.getEnderecoRua(), o.getEnderecoNumero(),
                o.getEnderecoComplemento(), o.getEnderecoBairro(),
                o.getEnderecoCidade(), o.getEnderecoEstado(),
                couponResponse, itens, paymentResponse, shipmentResponse, null
        );
        if (o.getStatus() == OrderStatus.AGUARDANDO_PAGAMENTO) {
            resposta.setPagarAte(o.getCriadoEm().plusMinutes(prazoMinutos)
                    .atZone(java.time.ZoneId.systemDefault()).toOffsetDateTime());
        }
        return resposta;
    }
}
