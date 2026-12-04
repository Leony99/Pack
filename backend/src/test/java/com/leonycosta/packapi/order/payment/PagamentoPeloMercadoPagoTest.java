package com.leonycosta.packapi.order.payment;

import com.leonycosta.packapi.enums.PaymentMetodo;
import com.leonycosta.packapi.enums.PaymentStatus;
import com.leonycosta.packapi.exception.BusinessException;
import com.leonycosta.packapi.order.order.Order;
import com.leonycosta.packapi.order.payment.gateway.GatewayDePagamento;
import com.leonycosta.packapi.order.payment.gateway.PagamentoNoGateway;
import com.leonycosta.packapi.support.IntegrationTest;
import com.leonycosta.packapi.support.Resposta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

// O pagamento com o Mercado Pago ligado, de ponta a ponta na API, com um Mercado Pago de mentira (GatewayDeMentira):
// o link de pagamento, o aviso assinado que marca o pedido como pago, o estorno ao cancelar e o cancelamento dos
// pedidos não pagos no prazo. O cliente HTTP de verdade tem o próprio teste (MercadoPagoTest).
@TestPropertySource(properties = "app.pagamento.mercado-pago.webhook-segredo=" + PagamentoPeloMercadoPagoTest.SEGREDO)
@Import(PagamentoPeloMercadoPagoTest.ComGatewayDeMentira.class)
class PagamentoPeloMercadoPagoTest extends IntegrationTest {

    static final String SEGREDO = "segredo-do-webhook-de-teste";

    @Autowired GatewayDeMentira mp;
    @Autowired PrazoDePagamento prazo;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void limpar() {
        mp.estornados.clear();
        mp.cancelados.clear();
        mp.falharEstorno = false;
    }

    // ------------------------------------------------------------------ link de pagamento

    @Test
    void clientePedeOPagamentoERecebeAPaginaDoMercadoPago() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);

        Resposta r = pagar(p, "PIX").esperar(201);

        assertThat(r.str("$.checkoutUrl")).isEqualTo("https://mp.teste/" + p.id() + "/PIX");
        assertThat(r.str("$.status")).isEqualTo("PENDENTE");
        assertThat(statusDoPedido(p)).isEqualTo("AGUARDANDO_PAGAMENTO");
        // o pedido mostra até quando dá para pagar (com o fuso, para o site mostrar a hora certa)
        assertThat(get("/orders/" + p.id(), p.cliente().token()).esperar(200).str("$.pagarAte"))
                .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}.*([+-]\\d{2}:\\d{2}|Z)");
    }

    @Test
    void clientePodePedirDeNovoETrocarOMetodo() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);
        pagar(p, "PIX").esperar(201);

        Resposta r = pagar(p, "CARTAO_CREDITO").esperar(201);

        assertThat(r.str("$.checkoutUrl")).endsWith("/CARTAO_CREDITO");
        assertThat(r.str("$.metodo")).isEqualTo("CARTAO_CREDITO");
    }

    @Test
    void boletoNaoEAceito() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);

        assertThat(pagar(p, "BOLETO").esperar(422).str("$.message")).contains("Pix ou cartão");
    }

    @Test
    void prazoVencidoNaoAbrePagamento() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);
        envelhecer(p, 31);

        assertThat(pagar(p, "PIX").esperar(422).str("$.message")).contains("prazo para pagar");
    }

    @Test
    void equipeNaoAprovaNoPainelOQueVemDoMercadoPago() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);
        String pagamento = pagar(p, "PIX").esperar(201).str("$.id");

        assertThat(patch("/payments/" + pagamento + "/status?status=APROVADO", admin()).esperar(422).str("$.message"))
                .contains("vem do Mercado Pago");
        assertThat(statusDoPedido(p)).isEqualTo("AGUARDANDO_PAGAMENTO");
    }

    // ------------------------------------------------------------------ aviso (webhook)

    @Test
    void avisoDePagamentoAprovadoMarcaOPedidoComoPago() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);
        pagar(p, "CARTAO_CREDITO").esperar(201);
        String id = mp.pagamento(p, PaymentStatus.APROVADO, p.total(), PaymentMetodo.PIX);

        aviso(id, true).esperar(200);

        assertThat(statusDoPedido(p)).isEqualTo("PAGO");
        Resposta pagamento = get("/orders/" + p.id() + "/payment", admin()).esperar(200);
        assertThat(pagamento.str("$.status")).isEqualTo("APROVADO");
        // o cliente escolheu cartão, mas pagou com Pix: vale o que o Mercado Pago diz
        assertThat(pagamento.str("$.metodo")).isEqualTo("PIX");

        // o mesmo aviso de novo (o Mercado Pago repete): nada muda
        aviso(id, true).esperar(200);
        assertThat(statusDoPedido(p)).isEqualTo("PAGO");
    }

    @Test
    void avisoSemAssinaturaOuComAssinaturaErradaERecusado() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);
        String id = mp.pagamento(p, PaymentStatus.APROVADO, p.total(), PaymentMetodo.PIX);

        aviso(id, false).esperar(401);
        executar(MockMvcRequestBuilders.post("/api/v1/pagamentos/mercado-pago?type=payment&data.id=" + id)).esperar(401);

        assertThat(statusDoPedido(p)).isEqualTo("AGUARDANDO_PAGAMENTO");
    }

    @Test
    void avisoComIdQueNaoENumeroERecusado() {
        executar(MockMvcRequestBuilders.post("/api/v1/pagamentos/mercado-pago?type=payment&data.id=abc")).esperar(400);
    }

    @Test
    void pagamentoComValorDiferenteNaoPagaOPedido() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);
        String id = mp.pagamento(p, PaymentStatus.APROVADO, new BigDecimal("1.00"), PaymentMetodo.PIX);

        aviso(id, true).esperar(200);

        assertThat(statusDoPedido(p)).isEqualTo("AGUARDANDO_PAGAMENTO");
    }

    @Test
    void pixGeradoFicaGuardadoEECanceladoSeOPedidoForCancelado() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);
        pagar(p, "PIX").esperar(201);
        String id = mp.pagamento(p, PaymentStatus.PENDENTE, p.total(), PaymentMetodo.PIX);
        aviso(id, true).esperar(200);

        post("/orders/" + p.id() + "/cancelar", null, p.cliente().token()).esperar(200);

        assertThat(mp.cancelados).containsExactly(id);
        assertThat(get("/orders/" + p.id() + "/payment", admin()).str("$.status")).isEqualTo("RECUSADO");
    }

    @Test
    void pagamentoQueChegaDepoisDoCancelamentoEDevolvido() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);
        post("/orders/" + p.id() + "/cancelar", null, p.cliente().token()).esperar(200);
        String id = mp.pagamento(p, PaymentStatus.APROVADO, p.total(), PaymentMetodo.PIX);

        aviso(id, true).esperar(200);

        assertThat(statusDoPedido(p)).isEqualTo("CANCELADO");
        assertThat(mp.estornados).containsExactly(id);
    }

    @Test
    void estornoFeitoNoPainelDoMercadoPagoCancelaOPedidoEDevolveOEstoque() {
        Variante v = novaVariante(80, 10);
        Pedido p = novoPedido(v, 1);
        String id = mp.pagamento(p, PaymentStatus.APROVADO, p.total(), PaymentMetodo.PIX);
        aviso(id, true).esperar(200);

        mp.mudar(id, PaymentStatus.ESTORNADO);
        aviso(id, true).esperar(200);

        assertThat(statusDoPedido(p)).isEqualTo("CANCELADO");
        assertThat(estoque(v)).isEqualTo(10);
        // já foi devolvido lá: a API não pede o estorno de novo
        assertThat(mp.estornados).isEmpty();
    }

    // ------------------------------------------------------------------ conferir na volta do Mercado Pago

    @Test
    void naVoltaDoMercadoPagoOClienteConfereEOPedidoFicaPagoSemEsperarOAviso() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);
        pagar(p, "PIX").esperar(201);
        mp.pagamento(p, PaymentStatus.RECUSADO, p.total(), PaymentMetodo.CARTAO_CREDITO);
        mp.pagamento(p, PaymentStatus.APROVADO, p.total(), PaymentMetodo.PIX);

        Resposta r = post("/orders/" + p.id() + "/payment/conferir", null, p.cliente().token()).esperar(200);

        assertThat(r.str("$.status")).isEqualTo("PAGO");
        assertThat(r.str("$.payment.status")).isEqualTo("APROVADO");
    }

    @Test
    void conferirSemPagamentoNoMercadoPagoNaoMudaNada() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);

        Resposta r = post("/orders/" + p.id() + "/payment/conferir", null, p.cliente().token()).esperar(200);

        assertThat(r.str("$.status")).isEqualTo("AGUARDANDO_PAGAMENTO");
    }

    @Test
    void outroClienteNaoConfereOPedido() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);

        post("/orders/" + p.id() + "/payment/conferir", null, novoCliente().token()).esperar(403);
    }

    // ------------------------------------------------------------------ cancelar pedido pago

    @Test
    void cancelarPedidoPagoDevolveODinheiroPeloMercadoPago() {
        Variante v = novaVariante(80, 10);
        Pedido p = novoPedido(v, 1);
        String id = mp.pagamento(p, PaymentStatus.APROVADO, p.total(), PaymentMetodo.CARTAO_CREDITO);
        aviso(id, true).esperar(200);

        post("/orders/" + p.id() + "/cancelar", null, p.cliente().token()).esperar(200);

        assertThat(mp.estornados).containsExactly(id);
        assertThat(get("/orders/" + p.id() + "/payment", admin()).str("$.status")).isEqualTo("ESTORNADO");
        assertThat(estoque(v)).isEqualTo(10);
    }

    @Test
    void seOEstornoFalharOPedidoContinuaPago() {
        Variante v = novaVariante(80, 10);
        Pedido p = novoPedido(v, 1);
        String id = mp.pagamento(p, PaymentStatus.APROVADO, p.total(), PaymentMetodo.PIX);
        aviso(id, true).esperar(200);
        mp.falharEstorno = true;

        post("/orders/" + p.id() + "/cancelar", null, p.cliente().token()).esperar(422);

        assertThat(statusDoPedido(p)).isEqualTo("PAGO");
        assertThat(estoque(v)).isEqualTo(9);
    }

    // ------------------------------------------------------------------ prazo para pagar

    @Test
    void pedidoNaoPagoNoPrazoECanceladoEAsPecasVoltam() {
        Variante v = novaVariante(80, 10);
        Pedido p = novoPedido(v, 2);
        pagar(p, "PIX").esperar(201);
        String pix = mp.pagamento(p, PaymentStatus.PENDENTE, p.total(), PaymentMetodo.PIX);
        envelhecer(p, 41);

        prazo.cancelarVencidos();

        assertThat(statusDoPedido(p)).isEqualTo("CANCELADO");
        assertThat(estoque(v)).isEqualTo(10);
        // o Pix gerado deixa de valer
        assertThat(mp.cancelados).contains(pix);
    }

    @Test
    void dentroDaFolgaOPedidoAindaEspera() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);
        envelhecer(p, 35);

        prazo.cancelarVencidos();

        assertThat(statusDoPedido(p)).isEqualTo("AGUARDANDO_PAGAMENTO");
    }

    @Test
    void avisoPerdidoDePagamentoAprovadoEAchadoAntesDeCancelar() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);
        mp.pagamento(p, PaymentStatus.APROVADO, p.total(), PaymentMetodo.PIX);
        envelhecer(p, 41);

        prazo.cancelarVencidos();

        assertThat(statusDoPedido(p)).isEqualTo("PAGO");
    }

    @Test
    void pagamentoRecebidoPorForaNaoVence() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);
        String atendente = novoFuncionario("ATENDENTE");
        post("/orders/" + p.id() + "/payment", corpo("metodo", "OUTRO", "valor", p.total()), atendente).esperar(201);
        envelhecer(p, 41);

        prazo.cancelarVencidos();

        assertThat(statusDoPedido(p)).isEqualTo("AGUARDANDO_PAGAMENTO");
    }

    // ------------------------------------------------------------------ ajudantes

    private Resposta pagar(Pedido p, String metodo) {
        return post("/orders/" + p.id() + "/payment", corpo("metodo", metodo, "valor", p.total()), p.cliente().token());
    }

    private String statusDoPedido(Pedido p) {
        return get("/orders/" + p.id(), admin()).esperar(200).str("$.status");
    }

    // o pedido passa a ter sido criado há `minutos`
    private void envelhecer(Pedido p, int minutos) {
        jdbc.update("UPDATE orders SET criado_em = ? WHERE id = ?::uuid",
                LocalDateTime.now().minusMinutes(minutos), p.id());
    }

    // o aviso que o Mercado Pago manda: "o pagamento <id> mudou", assinado com a chave secreta (ou com outra)
    private Resposta aviso(String id, boolean assinaturaCerta) {
        String requestId = UUID.randomUUID().toString();
        String ts = String.valueOf(System.currentTimeMillis() / 1000);
        String texto = "id:" + id + ";request-id:" + requestId + ";ts:" + ts + ";";
        String v1 = HexFormat.of().formatHex(hmac(assinaturaCerta ? SEGREDO : "chave-errada", texto));
        return executar(MockMvcRequestBuilders.post("/api/v1/pagamentos/mercado-pago?type=payment&data.id=" + id)
                .header("x-request-id", requestId)
                .header("x-signature", "ts=" + ts + ",v1=" + v1)
                .contentType("application/json")
                .content("{\"type\":\"payment\",\"data\":{\"id\":\"" + id + "\"}}"));
    }

    private static byte[] hmac(String chave, String texto) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(chave.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(texto.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ o Mercado Pago de mentira

    @TestConfiguration
    static class ComGatewayDeMentira {
        @Bean
        @Primary
        GatewayDeMentira gatewayDeMentira() {
            return new GatewayDeMentira();
        }
    }

    static class GatewayDeMentira implements GatewayDePagamento {
        private final AtomicLong proximoId = new AtomicLong(System.nanoTime() % 1_000_000_000L);
        final Map<String, PagamentoNoGateway> pagamentos = Collections.synchronizedMap(new LinkedHashMap<>());
        final List<String> estornados = new CopyOnWriteArrayList<>();
        final List<String> cancelados = new CopyOnWriteArrayList<>();
        volatile boolean falharEstorno;

        // um pagamento feito na página do Mercado Pago para o pedido; devolve o id dele
        String pagamento(Pedido p, PaymentStatus status, BigDecimal valor, PaymentMetodo metodo) {
            String id = String.valueOf(proximoId.incrementAndGet());
            pagamentos.put(id, new PagamentoNoGateway(id, UUID.fromString(p.id()), status, valor, "BRL", metodo));
            return id;
        }

        void mudar(String id, PaymentStatus status) {
            PagamentoNoGateway p = pagamentos.get(id);
            pagamentos.put(id, new PagamentoNoGateway(id, p.pedidoId(), status, p.valor(), p.moeda(), p.metodo()));
        }

        @Override
        public boolean ativo() {
            return true;
        }

        @Override
        public String linkDePagamento(Order pedido, PaymentMetodo metodo, LocalDateTime venceEm) {
            return "https://mp.teste/" + pedido.getId() + "/" + metodo;
        }

        @Override
        public Optional<PagamentoNoGateway> consultar(String id) {
            return Optional.ofNullable(pagamentos.get(id));
        }

        @Override
        public List<PagamentoNoGateway> doPedido(UUID pedidoId) {
            return pagamentos.values().stream().filter(p -> pedidoId.equals(p.pedidoId())).toList();
        }

        @Override
        public void estornar(String id) {
            if (falharEstorno) throw new BusinessException("Não foi possível devolver o pagamento no Mercado Pago agora");
            estornados.add(id);
        }

        @Override
        public void cancelar(String id) {
            cancelados.add(id);
        }
    }
}
