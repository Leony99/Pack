package com.leonycosta.packapi.order.payment.gateway;

import com.leonycosta.packapi.customer.customer.Customer;
import com.leonycosta.packapi.enums.PaymentMetodo;
import com.leonycosta.packapi.enums.PaymentStatus;
import com.leonycosta.packapi.exception.BusinessException;
import com.leonycosta.packapi.order.order.Order;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// O cliente do Mercado Pago contra um servidor HTTP local que imita a API dele: o que vai na preferência (o total, a
// referência do pedido, o método escolhido, o prazo), qual página volta, e como um pagamento dele vira o da Pack.
class MercadoPagoTest {

    private HttpServer servidor;
    // o que chegou em cada rota: "METODO /caminho" → corpo, e os cabeçalhos de interesse
    private final Map<String, String> recebido = new ConcurrentHashMap<>();
    private final Map<String, String> respostas = new ConcurrentHashMap<>();
    private final Map<String, Integer> status = new ConcurrentHashMap<>();

    private final Order pedido = new Order();

    @BeforeEach
    void subir() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/", troca -> {
            String rota = troca.getRequestMethod() + " " + troca.getRequestURI().getPath();
            recebido.put(rota, new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            recebido.put(rota + " query", String.valueOf(troca.getRequestURI().getQuery()));
            recebido.put(rota + " token", String.valueOf(troca.getRequestHeaders().getFirst("Authorization")));
            recebido.put(rota + " idempotencia", String.valueOf(troca.getRequestHeaders().getFirst("X-Idempotency-Key")));
            byte[] bytes = respostas.getOrDefault(rota, "{}").getBytes(StandardCharsets.UTF_8);
            troca.getResponseHeaders().add("Content-Type", "application/json");
            troca.sendResponseHeaders(status.getOrDefault(rota, 200), bytes.length);
            troca.getResponseBody().write(bytes);
            troca.close();
        });
        servidor.start();

        Customer cliente = new Customer();
        cliente.setEmail("cliente@teste.com");
        pedido.setId(UUID.fromString("0a1b2c3d-0000-0000-0000-000000000001"));
        pedido.setCustomer(cliente);
        pedido.setTotal(new BigDecimal("150.90"));
    }

    @AfterEach
    void descer() {
        servidor.stop(0);
    }

    private MercadoPago mercadoPago(String token, String site) {
        return new MercadoPago("http://127.0.0.1:" + servidor.getAddress().getPort(), token, site);
    }

    @Test
    void preferenciaLevaOTotalOPedidoEOPrazo() {
        respostas.put("POST /checkout/preferences",
                "{\"id\":\"pref-1\",\"init_point\":\"https://mp/real\",\"sandbox_init_point\":\"https://mp/sandbox\"}");

        String link = mercadoPago("APP_USR-token", "https://loja.teste")
                .linkDePagamento(pedido, PaymentMetodo.PIX, LocalDateTime.of(2026, 12, 2, 15, 30));

        assertThat(link).isEqualTo("https://mp/real");
        String corpo = recebido.get("POST /checkout/preferences");
        assertThat(recebido.get("POST /checkout/preferences token")).isEqualTo("Bearer APP_USR-token");
        assertThat(corpo)
                .contains("\"external_reference\":\"0a1b2c3d-0000-0000-0000-000000000001\"")
                .contains("\"unit_price\":150.90")
                .contains("\"currency_id\":\"BRL\"")
                .contains("\"title\":\"Pedido PACK 0A1B2C3D\"")
                .contains("\"email\":\"cliente@teste.com\"")
                .contains("\"expires\":true")
                .contains("\"expiration_date_to\":\"2026-12-02T15:30:00.000")
                .contains("\"success\":\"https://loja.teste/pedido/0a1b2c3d-0000-0000-0000-000000000001\"")
                .contains("\"auto_return\":\"approved\"")
                // escolheu Pix: a página não oferece cartão nem boleto
                .contains("{\"id\":\"credit_card\"}")
                .contains("{\"id\":\"ticket\"}")
                .doesNotContain("{\"id\":\"bank_transfer\"}");
    }

    @Test
    void cartaoTiraOPixDaPagina() {
        respostas.put("POST /checkout/preferences", "{\"init_point\":\"https://mp/real\"}");

        mercadoPago("APP_USR-token", "https://loja.teste")
                .linkDePagamento(pedido, PaymentMetodo.CARTAO_CREDITO, LocalDateTime.now().plusMinutes(30));

        assertThat(recebido.get("POST /checkout/preferences"))
                .contains("{\"id\":\"bank_transfer\"}")
                .doesNotContain("{\"id\":\"credit_card\"}");
    }

    @Test
    void tokenDeTesteUsaAPaginaDoSandboxESiteLocalNaoVoltaSozinho() {
        respostas.put("POST /checkout/preferences",
                "{\"init_point\":\"https://mp/real\",\"sandbox_init_point\":\"https://mp/sandbox\"}");

        String link = mercadoPago("TEST-token", "http://localhost:3000")
                .linkDePagamento(pedido, PaymentMetodo.PIX, LocalDateTime.now().plusMinutes(30));

        assertThat(link).isEqualTo("https://mp/sandbox");
        // o Mercado Pago só aceita a volta automática para endereço https
        assertThat(recebido.get("POST /checkout/preferences")).doesNotContain("auto_return");
    }

    @Test
    void mercadoPagoForaDoArViraMensagemParaOCliente() {
        status.put("POST /checkout/preferences", 500);

        assertThatThrownBy(() -> mercadoPago("APP_USR-token", "https://loja.teste")
                .linkDePagamento(pedido, PaymentMetodo.PIX, LocalDateTime.now().plusMinutes(30)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Não foi possível abrir o pagamento");
    }

    @Test
    void pagamentoDoMercadoPagoViraODaPack() {
        respostas.put("GET /v1/payments/123", """
                {"id": 123, "status": "approved", "transaction_amount": 150.90, "currency_id": "BRL",
                 "external_reference": "0a1b2c3d-0000-0000-0000-000000000001", "payment_type_id": "bank_transfer",
                 "payment_method_id": "pix"}
                """);

        PagamentoNoGateway p = mercadoPago("APP_USR-token", "https://loja.teste").consultar("123").orElseThrow();

        assertThat(p.id()).isEqualTo("123");
        assertThat(p.pedidoId()).isEqualTo(pedido.getId());
        assertThat(p.status()).isEqualTo(PaymentStatus.APROVADO);
        assertThat(p.valor()).isEqualByComparingTo("150.90");
        assertThat(p.moeda()).isEqualTo("BRL");
        assertThat(p.metodo()).isEqualTo(PaymentMetodo.PIX);
    }

    @Test
    void situacoesDoMercadoPago() {
        MercadoPago mp = mercadoPago("APP_USR-token", "https://loja.teste");
        Map<String, PaymentStatus> esperado = Map.of(
                "pending", PaymentStatus.PENDENTE, "in_process", PaymentStatus.PENDENTE,
                "rejected", PaymentStatus.RECUSADO, "cancelled", PaymentStatus.RECUSADO,
                "refunded", PaymentStatus.ESTORNADO, "charged_back", PaymentStatus.ESTORNADO);
        esperado.forEach((situacao, nossa) -> {
            respostas.put("GET /v1/payments/1", "{\"id\":1,\"status\":\"" + situacao + "\",\"payment_type_id\":\"credit_card\"}");
            PagamentoNoGateway p = mp.consultar("1").orElseThrow();
            assertThat(p.status()).as(situacao).isEqualTo(nossa);
            assertThat(p.metodo()).isEqualTo(PaymentMetodo.CARTAO_CREDITO);
        });
        // disputa aberta e referência que não é um pedido da Pack: a Pack não mexe
        respostas.put("GET /v1/payments/1", "{\"id\":1,\"status\":\"in_mediation\",\"external_reference\":\"outra-loja\"}");
        PagamentoNoGateway disputa = mp.consultar("1").orElseThrow();
        assertThat(disputa.status()).isNull();
        assertThat(disputa.pedidoId()).isNull();
    }

    @Test
    void pagamentoQueNaoExisteVemVazio() {
        status.put("GET /v1/payments/999", 404);

        assertThat(mercadoPago("APP_USR-token", "https://loja.teste").consultar("999")).isEmpty();
    }

    @Test
    void buscaOsPagamentosDoPedidoPelaReferencia() {
        respostas.put("GET /v1/payments/search", """
                {"results": [{"id": 1, "status": "rejected"}, {"id": 2, "status": "approved",
                 "external_reference": "0a1b2c3d-0000-0000-0000-000000000001"}]}
                """);

        var pagamentos = mercadoPago("APP_USR-token", "https://loja.teste").doPedido(pedido.getId());

        assertThat(recebido.get("GET /v1/payments/search query"))
                .contains("external_reference=0a1b2c3d-0000-0000-0000-000000000001");
        assertThat(pagamentos).extracting(PagamentoNoGateway::id).containsExactly("1", "2");
    }

    @Test
    void estornoMandaAChaveDeIdempotencia() {
        mercadoPago("APP_USR-token", "https://loja.teste").estornar("123");

        // a mesma chave em todas as tentativas: o Mercado Pago não devolve duas vezes
        assertThat(recebido.get("POST /v1/payments/123/refunds idempotencia")).isEqualTo("estorno-123");
    }

    @Test
    void estornoQueFalhaAvisaQuemCancelou() {
        status.put("POST /v1/payments/123/refunds", 400);

        assertThatThrownBy(() -> mercadoPago("APP_USR-token", "https://loja.teste").estornar("123"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Não foi possível devolver o pagamento");
    }

    @Test
    void cancelarOPixGeradoNaoLancaErroMesmoSeFalhar() {
        mercadoPago("APP_USR-token", "https://loja.teste").cancelar("123");
        assertThat(recebido.get("PUT /v1/payments/123")).contains("\"status\":\"cancelled\"");

        status.put("PUT /v1/payments/124", 500);
        mercadoPago("APP_USR-token", "https://loja.teste").cancelar("124");
    }
}
