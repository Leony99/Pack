package com.leonycosta.packapi.order.shipment;

import com.leonycosta.packapi.exception.BusinessException;
import com.leonycosta.packapi.order.shipment.etiqueta.EmissorDeEtiqueta;
import com.leonycosta.packapi.order.shipment.etiqueta.PedidoDaEtiqueta;
import com.leonycosta.packapi.order.shipment.etiqueta.RastreioDasEtiquetas;
import com.leonycosta.packapi.order.shipment.etiqueta.SituacaoDaEtiqueta;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

// A etiqueta pelo painel, de ponta a ponta na API, com um Melhor Envio de mentira (EmissorDeMentira): a compra cria
// o envio, o rastreio leva o envio sozinho a DESPACHADO e ENTREGUE, e cancelar o pedido cancela a etiqueta.
// O cliente HTTP de verdade tem o próprio teste (EtiquetaPeloMelhorEnvioTest).
@Import(EtiquetaPeloPainelTest.ComEmissorDeMentira.class)
class EtiquetaPeloPainelTest extends IntegrationTest {

    @Autowired EmissorDeMentira me;
    @Autowired RastreioDasEtiquetas rastreio;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void limpar() {
        me.recusar = null;
        me.recusarCancelamento = false;
    }

    // ------------------------------------------------------------------ compra

    @Test
    void etiquetaDePedidoPagoCriaOEnvioNoServicoEscolhido() {
        Pedido p = novoPedidoPago(novaVariante(80, 10));

        Resposta envio = gerar(p).esperar(201);

        assertThat(envio.str("$.status")).isEqualTo("PREPARANDO");
        assertThat(envio.str("$.transportadora")).isEqualTo("Correios PAC");
        assertThat(envio.<Boolean>ler("$.etiqueta")).isTrue();
        assertThat(statusDoPedido(p)).isEqualTo("EM_SEPARACAO");

        PedidoDaEtiqueta comprado = me.compradoPara(p.id());
        assertThat(comprado.servicoId()).isEqualTo("1");
        assertThat(comprado.destinatario().documento()).matches("\\d{11}");
        assertThat(comprado.destinatario().cep()).isEqualTo("20040020");
        assertThat(comprado.destinatario().bairro()).isEqualTo("Centro");
        assertThat(comprado.pecas()).hasSize(1);
        assertThat(comprado.pecas().getFirst().nome()).startsWith("Produto ");
        assertThat(comprado.pecas().getFirst().item().pesoGramas()).isEqualTo(300);
    }

    @Test
    void naoCompraEtiquetaDePedidoNaoPago() {
        Pedido p = novoPedido(novaVariante(80, 10), 1);

        assertThat(gerar(p).esperar(422).str("$.message")).contains("pedidos pagos");
        assertThat(me.compradoPara(p.id())).isNull();
    }

    @Test
    void segundoCliqueNaoCompraOutra() {
        Pedido p = novoPedidoPago(novaVariante(80, 10));
        gerar(p).esperar(201);

        assertThat(gerar(p).esperar(422).str("$.message")).contains("já possui um envio");
        assertThat(me.compras.stream().filter(c -> c.pedidoId().toString().equals(p.id()))).hasSize(1);
    }

    @Test
    void recusaDoMelhorEnvioNaoCriaEnvio() {
        Pedido p = novoPedidoPago(novaVariante(80, 10));
        me.recusar = "O Melhor Envio não vendeu a etiqueta: Saldo insuficiente.";

        assertThat(gerar(p).esperar(422).str("$.message")).isEqualTo(me.recusar);
        assertThat(statusDoPedido(p)).isEqualTo("PAGO");
        get("/orders/" + p.id() + "/shipment", admin()).esperar(404);
    }

    @Test
    void pedidoSemCpfNaoTemEtiqueta() {
        Pedido p = novoPedidoPago(novaVariante(80, 10));
        // um pedido de antes do CPF
        jdbc.update("UPDATE orders SET cliente_cpf = NULL WHERE id = ?", UUID.fromString(p.id()));

        assertThat(gerar(p).esperar(422).str("$.message")).contains("CPF");
    }

    @Test
    void soAEquipeCompraEtiqueta() {
        Pedido p = novoPedidoPago(novaVariante(80, 10));

        gerar(p, p.cliente().token()).esperar(403);
    }

    @Test
    void linkParaImprimir() {
        Pedido p = novoPedidoPago(novaVariante(80, 10));
        String envio = gerar(p).esperar(201).str("$.id");

        Resposta r = post("/shipments/" + envio + "/etiqueta/imprimir", null, admin()).esperar(200);

        assertThat(r.str("$.url")).isEqualTo("https://melhorenvio.teste/imprimir/" + me.etiquetaDe(p.id()));
    }

    @Test
    void envioRegistradoAMaoNaoTemEtiquetaParaImprimir() {
        Pedido p = novoPedidoPago(novaVariante(80, 10));
        String envio = post("/orders/" + p.id() + "/shipment", corpo("transportadora", "Correios"), admin())
                .esperar(201).str("$.id");

        post("/shipments/" + envio + "/etiqueta/imprimir", null, admin()).esperar(422);
    }

    // ------------------------------------------------------------------ rastreio

    @Test
    void rastreioLevaOEnvioSozinhoAteEntregue() {
        Pedido p = novoPedidoPago(novaVariante(80, 10));
        gerar(p).esperar(201);
        String etiqueta = me.etiquetaDe(p.id());

        // gerada, ainda não postada: nada muda
        me.situacoes.put(etiqueta, new SituacaoDaEtiqueta(etiqueta, "generated", null));
        rastreio.conferirTodos();
        assertThat(get("/orders/" + p.id() + "/shipment", admin()).str("$.status")).isEqualTo("PREPARANDO");

        me.situacoes.put(etiqueta, new SituacaoDaEtiqueta(etiqueta, "posted", "AA123456789BR"));
        rastreio.conferirTodos();
        Resposta envio = get("/orders/" + p.id() + "/shipment", p.cliente().token()).esperar(200);
        assertThat(envio.str("$.status")).isEqualTo("DESPACHADO");
        assertThat(envio.str("$.codigoRastreio")).isEqualTo("AA123456789BR");
        assertThat(statusDoPedido(p)).isEqualTo("ENVIADO");

        me.situacoes.put(etiqueta, new SituacaoDaEtiqueta(etiqueta, "delivered", "AA123456789BR"));
        rastreio.conferirTodos();
        assertThat(statusDoPedido(p)).isEqualTo("ENTREGUE");
    }

    @Test
    void painelConfereORastreioAoAbrirOPedido() {
        Pedido p = novoPedidoPago(novaVariante(80, 10));
        String envio = gerar(p).esperar(201).str("$.id");
        String etiqueta = me.etiquetaDe(p.id());
        me.situacoes.put(etiqueta, new SituacaoDaEtiqueta(etiqueta, "posted", "BB987654321BR"));

        Resposta r = post("/shipments/" + envio + "/conferir", null, admin()).esperar(200);

        assertThat(r.str("$.status")).isEqualTo("DESPACHADO");
        assertThat(r.str("$.codigoRastreio")).isEqualTo("BB987654321BR");
    }

    // ------------------------------------------------------------------ cancelamento

    @Test
    void cancelarOPedidoCancelaAEtiquetaEEstorna() {
        Variante v = novaVariante(80, 10);
        Pedido p = novoPedidoPago(v);
        gerar(p).esperar(201);

        patch("/orders/" + p.id() + "/status?status=CANCELADO", admin()).esperar(200);

        assertThat(me.canceladas).contains(me.etiquetaDe(p.id()));
        assertThat(get("/orders/" + p.id() + "/payment", admin()).str("$.status")).isEqualTo("ESTORNADO");
        assertThat(estoque(v)).isEqualTo(10);
    }

    @Test
    void etiquetaJaPostadaNaoDeixaCancelar() {
        Pedido p = novoPedidoPago(novaVariante(80, 10));
        gerar(p).esperar(201);
        me.recusarCancelamento = true;

        assertThat(patch("/orders/" + p.id() + "/status?status=CANCELADO", admin()).esperar(422).str("$.message"))
                .contains("já foi postada");
        assertThat(statusDoPedido(p)).isEqualTo("EM_SEPARACAO");
        assertThat(get("/orders/" + p.id() + "/payment", admin()).str("$.status")).isEqualTo("APROVADO");
    }

    // ------------------------------------------------------------------ atalhos

    private Resposta gerar(Pedido p) {
        return gerar(p, admin());
    }

    private Resposta gerar(Pedido p, String token) {
        return post("/orders/" + p.id() + "/etiqueta", null, token);
    }

    private String statusDoPedido(Pedido p) {
        return get("/orders/" + p.id(), admin()).esperar(200).str("$.status");
    }

    @TestConfiguration
    static class ComEmissorDeMentira {
        @Bean
        @Primary
        EmissorDeMentira emissorDeMentira() {
            return new EmissorDeMentira();
        }
    }

    static class EmissorDeMentira implements EmissorDeEtiqueta {
        final List<PedidoDaEtiqueta> compras = new CopyOnWriteArrayList<>();
        final Map<String, String> etiquetaPorPedido = new ConcurrentHashMap<>();
        final Map<String, SituacaoDaEtiqueta> situacoes = new ConcurrentHashMap<>();
        final List<String> canceladas = new CopyOnWriteArrayList<>();
        volatile String recusar;
        volatile boolean recusarCancelamento;

        PedidoDaEtiqueta compradoPara(String pedidoId) {
            return compras.stream().filter(c -> c.pedidoId().toString().equals(pedidoId)).findFirst().orElse(null);
        }

        String etiquetaDe(String pedidoId) {
            return etiquetaPorPedido.get(pedidoId);
        }

        @Override
        public boolean ativo() {
            return true;
        }

        @Override
        public List<String> comprar(PedidoDaEtiqueta pedido) {
            if (recusar != null) throw new BusinessException(recusar);
            compras.add(pedido);
            String id = "me-" + UUID.randomUUID();
            etiquetaPorPedido.put(pedido.pedidoId().toString(), id);
            return List.of(id);
        }

        @Override
        public String linkParaImprimir(List<String> ids) {
            return "https://melhorenvio.teste/imprimir/" + String.join(",", ids);
        }

        @Override
        public List<SituacaoDaEtiqueta> situacao(List<String> ids) {
            return ids.stream().map(situacoes::get).filter(s -> s != null).toList();
        }

        @Override
        public void cancelar(List<String> ids) {
            if (recusarCancelamento) {
                throw new BusinessException("Não foi possível cancelar a etiqueta no Melhor Envio (já foi postada?)");
            }
            canceladas.addAll(ids);
        }
    }
}
