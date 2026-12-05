package com.leonycosta.packapi.order.shipment.etiqueta;

import com.leonycosta.packapi.exception.BusinessException;
import com.leonycosta.packapi.order.frete.ItemDoFrete;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// O cliente das etiquetas contra um servidor HTTP local que imita a API do Melhor Envio: a cotação do serviço
// escolhido, uma etiqueta no carrinho por pacote (com remetente, destinatário e declaração de conteúdo), a compra,
// a geração, o link para imprimir, o rastreio e o cancelamento. E a mensagem dele quando recusa (ex.: sem saldo).
class EtiquetaPeloMelhorEnvioTest {

    private HttpServer servidor;
    // "METODO /caminho" → corpos recebidos, na ordem
    private final Map<String, List<String>> recebido = new ConcurrentHashMap<>();
    private final Map<String, String> respostas = new ConcurrentHashMap<>();
    private final Map<String, Integer> status = new ConcurrentHashMap<>();
    private final List<String> chamadas = new CopyOnWriteArrayList<>();
    private volatile String userAgent;
    private int carrinhos;

    private final PedidoDaEtiqueta.Pessoa loja = new PedidoDaEtiqueta.Pessoa("Loja Pack", "52998224725",
            "(21) 99999-0000", "loja@teste.com", "01001000", "Praça da Sé", "100", "", "Sé", "São Paulo", "SP");
    private final PedidoDaEtiqueta pedido = new PedidoDaEtiqueta(
            UUID.fromString("0a1b2c3d-0000-0000-0000-000000000001"), "1", "PAC", "Correios",
            new PedidoDaEtiqueta.Pessoa("Ana Cliente", "11144477735", "21988887777", "ana@teste.com", "20040020",
                    "Rua Teste", "1", "apto 2", "Centro", "Rio de Janeiro", "RJ"),
            List.of(new PedidoDaEtiqueta.Peca("item-1", "Camiseta Preta",
                            new ItemDoFrete(UUID.randomUUID(), 300, 4, 25, 30, new BigDecimal("129.90"), 2)),
                    new PedidoDaEtiqueta.Peca("item-2", "Moletom",
                            new ItemDoFrete(UUID.randomUUID(), 800, 10, 30, 40, new BigDecimal("259.90"), 1))));

    @BeforeEach
    void subir() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/", troca -> {
            String rota = troca.getRequestMethod() + " " + troca.getRequestURI().getPath();
            chamadas.add(rota);
            recebido.computeIfAbsent(rota, r -> new CopyOnWriteArrayList<>())
                    .add(new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            userAgent = troca.getRequestHeaders().getFirst("User-Agent");
            String resposta = respostas.getOrDefault(rota, "{}");
            if (rota.equals("POST /api/v2/me/cart") && !respostas.containsKey(rota)) resposta = "{\"id\":\"etiqueta-" + (++carrinhos) + "\"}";
            byte[] bytes = resposta.getBytes(StandardCharsets.UTF_8);
            troca.getResponseHeaders().add("Content-Type", "application/json");
            troca.sendResponseHeaders(status.getOrDefault(rota, 200), bytes.length);
            troca.getResponseBody().write(bytes);
            troca.close();
        });
        servidor.start();
        // o PAC num pacote só, com as duas peças
        respostas.put("POST /api/v2/me/shipment/calculate", """
                [{"id": 1, "name": "PAC", "price": "23.10", "company": {"id": 1, "name": "Correios"},
                  "packages": [{"dimensions": {"height": 14, "width": 30, "length": 40}, "weight": "1.40",
                                "products": [{"id": "item-1", "quantity": 2}, {"id": "item-2", "quantity": 1}]}]}]
                """);
    }

    @AfterEach
    void descer() {
        servidor.stop(0);
    }

    private EtiquetaPeloMelhorEnvio melhorEnvio(PedidoDaEtiqueta.Pessoa remetente) {
        return new EtiquetaPeloMelhorEnvio("http://127.0.0.1:" + servidor.getAddress().getPort(), "token-teste",
                "PACK (teste)", remetente, "1,2,3");
    }

    private String ultimo(String rota) {
        List<String> corpos = recebido.get(rota);
        return corpos == null ? null : corpos.getLast();
    }

    @Test
    void compraUmaEtiquetaPorPacoteComADeclaracaoDeConteudo() {
        List<String> ids = melhorEnvio(loja).comprar(pedido);

        assertThat(ids).containsExactly("etiqueta-1");
        assertThat(chamadas).containsExactly("POST /api/v2/me/shipment/calculate", "POST /api/v2/me/cart",
                "POST /api/v2/me/shipment/checkout", "POST /api/v2/me/shipment/generate");
        assertThat(userAgent).isEqualTo("PACK (teste)");
        // a cotação só do serviço que o cliente escolheu
        assertThat(ultimo("POST /api/v2/me/shipment/calculate")).contains("\"services\":\"1\"");
        assertThat(ultimo("POST /api/v2/me/cart"))
                .contains("\"service\":1")
                .contains("\"document\":\"52998224725\"")
                .contains("\"document\":\"11144477735\"")
                .contains("\"postal_code\":\"20040020\"")
                .contains("\"district\":\"Centro\"")
                .contains("\"state_abbr\":\"RJ\"")
                .contains("\"phone\":\"21999990000\"")
                .contains("\"name\":\"Camiseta Preta\"")
                .contains("\"quantity\":2")
                .contains("\"height\":14")
                .contains("\"weight\":1.40")
                // sem nota fiscal: declaração de conteúdo, com o valor das peças (2 × 129,90 + 259,90)
                .contains("\"non_commercial\":true")
                .contains("\"insurance_value\":519.70")
                .contains("PACK 0A1B2C3D");
        assertThat(ultimo("POST /api/v2/me/shipment/checkout")).isEqualTo("{\"orders\":[\"etiqueta-1\"]}");
    }

    @Test
    void cotacaoDeUmServicoSoVemComoObjetoENaoComoLista() {
        // com "services" de um serviço só, o Melhor Envio responde o objeto dele, sem a lista em volta
        respostas.put("POST /api/v2/me/shipment/calculate", """
                {"id": 1, "name": "PAC", "price": "23.10", "company": {"id": 1, "name": "Correios"},
                 "packages": [{"dimensions": {"height": 14, "width": 30, "length": 40}, "weight": "1.40",
                               "products": [{"id": "item-1", "quantity": 2}, {"id": "item-2", "quantity": 1}]}]}
                """);

        assertThat(melhorEnvio(loja).comprar(pedido)).containsExactly("etiqueta-1");
        assertThat(ultimo("POST /api/v2/me/cart")).contains("\"service\":1");
    }

    @Test
    void pedidoQueNaoCabeNumaCaixaViraDuasEtiquetas() {
        respostas.put("POST /api/v2/me/shipment/calculate", """
                [{"id": 1, "name": "PAC", "company": {"name": "Correios"}, "packages": [
                  {"dimensions": {"height": 8, "width": 25, "length": 30}, "weight": "0.60",
                   "products": [{"id": "item-1", "quantity": 2}]},
                  {"dimensions": {"height": 10, "width": 30, "length": 40}, "weight": "0.80",
                   "products": [{"id": "item-2", "quantity": 1}]}]}]
                """);

        List<String> ids = melhorEnvio(loja).comprar(pedido);

        assertThat(ids).containsExactly("etiqueta-1", "etiqueta-2");
        List<String> carrinhos = recebido.get("POST /api/v2/me/cart");
        assertThat(carrinhos.get(0)).contains("Camiseta Preta").doesNotContain("Moletom").contains("259.80");
        assertThat(carrinhos.get(1)).contains("Moletom").doesNotContain("Camiseta Preta");
        assertThat(ultimo("POST /api/v2/me/shipment/checkout")).contains("etiqueta-1").contains("etiqueta-2");
    }

    @Test
    void pedidoSemOIdDoServicoAchaPeloNome() {
        PedidoDaEtiqueta antigo = new PedidoDaEtiqueta(pedido.pedidoId(), null, "PAC", "Correios",
                pedido.destinatario(), pedido.pecas());

        melhorEnvio(loja).comprar(antigo);

        assertThat(ultimo("POST /api/v2/me/shipment/calculate")).contains("\"services\":\"1,2,3\"");
        assertThat(ultimo("POST /api/v2/me/cart")).contains("\"service\":1");
    }

    @Test
    void semSaldoMostraAMensagemDoMelhorEnvioETiraDoCarrinho() {
        status.put("POST /api/v2/me/shipment/checkout", 422);
        respostas.put("POST /api/v2/me/shipment/checkout", "{\"message\":\"Saldo insuficiente para a compra.\"}");

        assertThatThrownBy(() -> melhorEnvio(loja).comprar(pedido))
                .isInstanceOf(BusinessException.class)
                .hasMessage("O Melhor Envio não vendeu a etiqueta: Saldo insuficiente para a compra.");
        assertThat(chamadas).contains("DELETE /api/v2/me/cart/etiqueta-1")
                .doesNotContain("POST /api/v2/me/shipment/generate");
    }

    @Test
    void errosDeCampoDoMelhorEnvioVaoParaAEquipe() {
        status.put("POST /api/v2/me/cart", 422);
        respostas.put("POST /api/v2/me/cart",
                "{\"message\":\"The given data was invalid.\",\"errors\":{\"to.document\":[\"O documento é inválido.\"]}}");

        assertThatThrownBy(() -> melhorEnvio(loja).comprar(pedido))
                .hasMessage("O Melhor Envio não vendeu a etiqueta: O documento é inválido.");
    }

    @Test
    void motivoNoCampoErrorTambemVaiParaAEquipe() {
        // visto no sandbox: entrega no mesmo CEP da loja, com o motivo em "error", e não em "message"
        status.put("POST /api/v2/me/cart", 422);
        respostas.put("POST /api/v2/me/cart", "{\"error\":\"O remetente e o destinatário não podem ser iguais.\"}");

        assertThatThrownBy(() -> melhorEnvio(loja).comprar(pedido))
                .hasMessage("O Melhor Envio não vendeu a etiqueta: O remetente e o destinatário não podem ser iguais.");
    }

    @Test
    void servicoQueNaoAtendeMaisORecusa() {
        respostas.put("POST /api/v2/me/shipment/calculate",
                "[{\"id\": 1, \"name\": \"PAC\", \"error\": \"Serviço indisponível para o trecho.\"}]");

        assertThatThrownBy(() -> melhorEnvio(loja).comprar(pedido))
                .hasMessageContaining("O PAC não está disponível para este endereço agora (Serviço indisponível");
        assertThat(chamadas).doesNotContain("POST /api/v2/me/cart");
    }

    @Test
    void semOsDadosDoRemetenteNaoCompra() {
        PedidoDaEtiqueta.Pessoa semEndereco = new PedidoDaEtiqueta.Pessoa("Loja", "52998224725", "21999990000",
                null, "01001000", "", "", "", "", "", "");

        assertThatThrownBy(() -> melhorEnvio(semEndereco).comprar(pedido)).hasMessageContaining("REMETENTE_");
        assertThat(chamadas).isEmpty();
    }

    @Test
    void cnpjVaiComoDocumentoDaEmpresa() {
        PedidoDaEtiqueta.Pessoa comCnpj = new PedidoDaEtiqueta.Pessoa("Pack Ltda", "11222333000181", "21999990000",
                null, "01001000", "Praça da Sé", "100", "", "Sé", "São Paulo", "SP");

        melhorEnvio(comCnpj).comprar(pedido);

        assertThat(ultimo("POST /api/v2/me/cart")).contains("\"company_document\":\"11222333000181\"");
    }

    @Test
    void linkParaImprimirGeraDeNovoEPedeOPdfPublico() {
        respostas.put("POST /api/v2/me/shipment/print", "{\"url\":\"https://melhorenvio.teste/imprimir/abc\"}");

        String url = melhorEnvio(loja).linkParaImprimir(List.of("etiqueta-1"));

        assertThat(url).isEqualTo("https://melhorenvio.teste/imprimir/abc");
        assertThat(chamadas).containsExactly("POST /api/v2/me/shipment/generate", "POST /api/v2/me/shipment/print");
        assertThat(ultimo("POST /api/v2/me/shipment/print")).contains("\"mode\":\"public\"");
    }

    @Test
    void rastreioTrazASituacaoEOCodigo() {
        respostas.put("POST /api/v2/me/shipment/tracking", """
                {"etiqueta-1": {"id": "etiqueta-1", "status": "posted", "tracking": "AA123456789BR"},
                 "etiqueta-2": {"id": "etiqueta-2", "status": "generated", "tracking": null}}
                """);

        List<SituacaoDaEtiqueta> situacoes = melhorEnvio(loja).situacao(List.of("etiqueta-1", "etiqueta-2"));

        assertThat(situacoes).containsExactly(
                new SituacaoDaEtiqueta("etiqueta-1", "posted", "AA123456789BR"),
                new SituacaoDaEtiqueta("etiqueta-2", "generated", null));
        assertThat(situacoes.get(0).postada()).isTrue();
        assertThat(situacoes.get(1).postada()).isFalse();
    }

    @Test
    void cancelaCadaEtiquetaEAvisaSeNaoDer() {
        // a resposta do sandbox: cancelada, com o reembolso ainda pendente
        respostas.put("POST /api/v2/me/shipment/cancel",
                "{\"key\":\"k-1\",\"etiqueta-1\":{\"canceled\":true,\"status\":\"pending\"}}");
        melhorEnvio(loja).cancelar(List.of("etiqueta-1"));
        assertThat(ultimo("POST /api/v2/me/shipment/cancel")).contains("\"id\":\"etiqueta-1\"");

        // 200, mas sem cancelar: o pedido não pode seguir para o estorno
        respostas.put("POST /api/v2/me/shipment/cancel",
                "{\"etiqueta-1\":{\"canceled\":false,\"message\":\"Envio em processamento.\"}}");
        assertThatThrownBy(() -> melhorEnvio(loja).cancelar(List.of("etiqueta-1")))
                .hasMessage("O Melhor Envio não cancelou a etiqueta: Envio em processamento.");
        respostas.put("POST /api/v2/me/shipment/cancel", "{}");
        assertThatThrownBy(() -> melhorEnvio(loja).cancelar(List.of("etiqueta-1")))
                .hasMessageContaining("não cancelou a etiqueta");

        status.put("POST /api/v2/me/shipment/cancel", 422);
        respostas.put("POST /api/v2/me/shipment/cancel", "{\"message\":\"Etiqueta já postada.\"}");
        assertThatThrownBy(() -> melhorEnvio(loja).cancelar(List.of("etiqueta-1")))
                .hasMessageContaining("Etiqueta já postada.");
    }
}
