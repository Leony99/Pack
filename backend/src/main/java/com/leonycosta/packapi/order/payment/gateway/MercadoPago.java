package com.leonycosta.packapi.order.payment.gateway;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.leonycosta.packapi.enums.PaymentMetodo;
import com.leonycosta.packapi.enums.PaymentStatus;
import com.leonycosta.packapi.exception.BusinessException;
import com.leonycosta.packapi.order.order.Order;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

// Pagamento pelo Checkout Pro do Mercado Pago (https://www.mercadopago.com.br/developers), sem biblioteca própria:
// chamadas REST com o token da conta, como o frete do Melhor Envio.
//
//   - linkDePagamento: cria uma "preferência" (o pedido com o total, o método escolhido e o prazo) e devolve a página
//     do Mercado Pago onde o cliente paga. O id do pedido vai como referência (external_reference), e é por ele que
//     a API reconhece o pagamento depois;
//   - consultar e doPedido: a API pergunta ao Mercado Pago a situação real do pagamento (o aviso só diz "mudou");
//   - estornar e cancelar: devolve o dinheiro de um pedido cancelado e invalida o Pix de um pedido que não será pago.
//
// Token de teste (TEST-...): a página é a do sandbox, onde só se paga com cartões e contas de teste.
public class MercadoPago implements GatewayDePagamento {

    private static final Logger LOG = LoggerFactory.getLogger(MercadoPago.class);
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX");

    private final RestClient http;
    private final String token;
    private final String siteUrl;

    public MercadoPago(String url, String token, String siteUrl) {
        this.token = token;
        this.siteUrl = siteUrl.replaceAll("/+$", "");
        SimpleClientHttpRequestFactory tempos = new SimpleClientHttpRequestFactory();
        tempos.setConnectTimeout(Duration.ofSeconds(5));
        tempos.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder()
                .baseUrl(url.replaceAll("/+$", ""))
                .requestFactory(tempos)
                .defaultHeader("Authorization", "Bearer " + token)
                .build();
    }

    @Override
    public boolean ativo() {
        return true;
    }

    @Override
    public String linkDePagamento(Order pedido, PaymentMetodo metodo, LocalDateTime venceEm) {
        Preferencia criada;
        try {
            criada = http.post()
                    .uri("/checkout/preferences")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(preferencia(pedido, metodo, venceEm))
                    .retrieve()
                    .body(Preferencia.class);
        } catch (Exception e) {
            LOG.warn("Mercado Pago não criou o pagamento do pedido {}: {}", pedido.getId(), e.getMessage());
            throw new BusinessException("Não foi possível abrir o pagamento agora. Tente de novo em instantes");
        }
        String link = criada == null ? null : token.startsWith("TEST-") ? criada.sandboxInitPoint() : criada.initPoint();
        if (link == null || !link.startsWith("https://")) {
            throw new BusinessException("Não foi possível abrir o pagamento agora. Tente de novo em instantes");
        }
        return link;
    }

    // O pedido inteiro como um item só, pelo total que a API calculou (produtos, cupom e frete): o Mercado Pago cobra
    // exatamente o total do pedido, e a API confere esse valor quando o pagamento é aprovado
    private Map<String, Object> preferencia(Order pedido, PaymentMetodo metodo, LocalDateTime venceEm) {
        String id = pedido.getId().toString();
        String pagina = siteUrl + "/pedido/" + id;
        Map<String, Object> corpo = new HashMap<>();
        corpo.put("items", List.of(Map.of(
                "id", id,
                "title", "Pedido PACK " + id.substring(0, 8).toUpperCase(),
                "quantity", 1,
                "currency_id", "BRL",
                "unit_price", pedido.getTotal())));
        corpo.put("payer", Map.of("email", pedido.getCustomer().getEmail()));
        corpo.put("external_reference", id);
        corpo.put("statement_descriptor", "PACK");
        corpo.put("payment_methods", Map.of("excluded_payment_types", excluidos(metodo).stream()
                .map(tipo -> Map.of("id", tipo)).toList()));
        // depois do prazo, a página não aceita mais pagamento (o pedido é cancelado e as peças voltam para a loja)
        String vence = venceEm.atZone(ZoneId.systemDefault()).format(DATA);
        corpo.put("expires", true);
        corpo.put("expiration_date_to", vence);
        corpo.put("back_urls", Map.of("success", pagina, "pending", pagina, "failure", pagina));
        // volta sozinho para o site depois de aprovado (o Mercado Pago só aceita com endereço https)
        if (pagina.startsWith("https://")) {
            corpo.put("auto_return", "approved");
        }
        return corpo;
    }

    // A página mostra só o que o cliente escolheu no checkout: Pix ou cartão (boleto não: leva dias, e o pedido vence)
    private static List<String> excluidos(PaymentMetodo metodo) {
        return metodo == PaymentMetodo.PIX
                ? List.of("credit_card", "debit_card", "prepaid_card", "ticket", "atm")
                : List.of("bank_transfer", "ticket", "atm");
    }

    @Override
    public Optional<PagamentoNoGateway> consultar(String id) {
        try {
            Pagamento p = http.get().uri("/v1/payments/{id}", id).accept(MediaType.APPLICATION_JSON)
                    .retrieve().body(Pagamento.class);
            return Optional.ofNullable(p).map(pagamento -> pagamento.traduzido());
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }

    @Override
    public List<PagamentoNoGateway> doPedido(UUID pedidoId) {
        Busca busca = http.get()
                .uri("/v1/payments/search?external_reference={id}&sort=date_created&criteria=desc", pedidoId)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve().body(Busca.class);
        return busca == null || busca.results() == null ? List.of()
                : busca.results().stream().map(pagamento -> pagamento.traduzido()).toList();
    }

    @Override
    public void estornar(String id) {
        try {
            http.post()
                    .uri("/v1/payments/{id}/refunds", id)
                    // a mesma chave em todas as tentativas: o Mercado Pago não devolve o dinheiro duas vezes
                    .header("X-Idempotency-Key", "estorno-" + id)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of())
                    .retrieve()
                    .toBodilessEntity();
            LOG.info("Mercado Pago: pagamento {} estornado", id);
        } catch (Exception e) {
            LOG.warn("Mercado Pago não estornou o pagamento {}: {}", id, e.getMessage());
            throw new BusinessException("Não foi possível devolver o pagamento no Mercado Pago agora. "
                    + "Tente de novo em alguns minutos");
        }
    }

    @Override
    public void cancelar(String id) {
        try {
            http.put()
                    .uri("/v1/payments/{id}", id)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("status", "cancelled"))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception e) {
            LOG.warn("Mercado Pago não cancelou o pagamento {}: {}", id, e.getMessage());
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Preferencia(String id, @JsonProperty("init_point") String initPoint,
                       @JsonProperty("sandbox_init_point") String sandboxInitPoint) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Busca(List<Pagamento> results) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Pagamento(Long id, String status, @JsonProperty("transaction_amount") BigDecimal valor,
                     @JsonProperty("currency_id") String moeda,
                     @JsonProperty("external_reference") String referencia,
                     @JsonProperty("payment_type_id") String tipo) {

        PagamentoNoGateway traduzido() {
            return new PagamentoNoGateway(String.valueOf(id), pedido(), situacao(), valor, moeda, metodo());
        }

        private UUID pedido() {
            try {
                return referencia == null ? null : UUID.fromString(referencia);
            } catch (IllegalArgumentException naoEDaPack) {
                return null;
            }
        }

        private PaymentStatus situacao() {
            if (status == null) return null;
            return switch (status) {
                case "approved" -> PaymentStatus.APROVADO;
                case "pending", "in_process", "authorized" -> PaymentStatus.PENDENTE;
                case "rejected", "cancelled" -> PaymentStatus.RECUSADO;
                case "refunded", "charged_back" -> PaymentStatus.ESTORNADO;
                // in_mediation (disputa aberta): a loja acompanha pelo painel do Mercado Pago
                default -> null;
            };
        }

        private PaymentMetodo metodo() {
            if (tipo == null) return null;
            return switch (tipo) {
                case "bank_transfer" -> PaymentMetodo.PIX;
                case "credit_card" -> PaymentMetodo.CARTAO_CREDITO;
                case "debit_card", "prepaid_card" -> PaymentMetodo.CARTAO_DEBITO;
                case "ticket" -> PaymentMetodo.BOLETO;
                default -> null;
            };
        }
    }
}
