package com.leonycosta.packapi.order.frete;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

// O cliente do Melhor Envio contra um servidor HTTP local que imita a API dele: o que vai na requisição (token,
// origem, destino, peças em kg) e como a resposta vira opções (sem os serviços com erro, da mais barata à mais cara).
// Se o Melhor Envio falhar, a cotação sai da tabela de reserva.
class FretePeloMelhorEnvioTest {

    private HttpServer servidor;
    private final AtomicReference<String> corpoRecebido = new AtomicReference<>();
    private final AtomicReference<String> tokenRecebido = new AtomicReference<>();
    private final AtomicReference<String> userAgentRecebido = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String resposta = "[]";

    private final List<ItemDoFrete> itens = List.of(
            new ItemDoFrete(UUID.randomUUID(), 350, 4, 25, 30, new BigDecimal("129.90"), 2));

    @BeforeEach
    void subir() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/api/v2/me/shipment/calculate", troca -> {
            corpoRecebido.set(new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            tokenRecebido.set(troca.getRequestHeaders().getFirst("Authorization"));
            userAgentRecebido.set(troca.getRequestHeaders().getFirst("User-Agent"));
            byte[] bytes = resposta.getBytes(StandardCharsets.UTF_8);
            troca.getResponseHeaders().add("Content-Type", "application/json");
            troca.sendResponseHeaders(status, bytes.length);
            troca.getResponseBody().write(bytes);
            troca.close();
        });
        servidor.start();
    }

    @AfterEach
    void descer() {
        servidor.stop(0);
    }

    private FretePeloMelhorEnvio cliente() {
        return new FretePeloMelhorEnvio("http://127.0.0.1:" + servidor.getAddress().getPort(), "token-teste",
                "01001000", "1,2,3", "PACK (teste)", new FretePorTabela());
    }

    @Test
    void mandaOrigemDestinoEPecasEmQuilos() {
        cliente().calcular("20040020", itens);

        assertThat(tokenRecebido.get()).isEqualTo("Bearer token-teste");
        assertThat(userAgentRecebido.get()).isEqualTo("PACK (teste)");
        assertThat(corpoRecebido.get())
                .contains("\"from\":{\"postal_code\":\"01001000\"}")
                .contains("\"to\":{\"postal_code\":\"20040020\"}")
                .contains("\"weight\":0.350")
                .contains("\"quantity\":2")
                .contains("\"insurance_value\":129.90")
                .contains("\"services\":\"1,2,3\"");
    }

    @Test
    void deixaDeForaOsServicosComErroEOrdenaPeloPreco() {
        resposta = """
                [
                  {"id": 2, "name": "SEDEX", "price": "41.37", "delivery_time": 3, "company": {"id": 1, "name": "Correios"}},
                  {"id": 1, "name": "PAC", "price": "23.10", "custom_price": "24.10", "delivery_time": 7,
                   "custom_delivery_time": 8, "company": {"id": 1, "name": "Correios"}},
                  {"id": 3, "name": ".Package", "error": "Transportadora não atende este trecho.",
                   "company": {"id": 2, "name": "Jadlog"}}
                ]
                """;

        Cotacao cotacao = cliente().calcular("20040020", itens);
        List<OpcaoDeFrete> opcoes = cotacao.opcoes();

        assertThat(cotacao.daReserva()).isFalse();
        assertThat(opcoes).extracting(OpcaoDeFrete::id).containsExactly("1", "2");
        // custom_*: o preço e o prazo com os ajustes da conta, quando existem
        assertThat(opcoes.getFirst()).isEqualTo(
                new OpcaoDeFrete("1", "PAC", "Correios", new BigDecimal("24.10"), 8));
        assertThat(opcoes.get(1).preco()).isEqualByComparingTo("41.37");
    }

    @Test
    void melhorEnvioForaDoArUsaATabelaDeReserva() {
        status = 500;
        resposta = "{\"message\": \"erro\"}";

        Cotacao cotacao = cliente().calcular("20040020", itens);

        assertThat(cotacao.opcoes()).isEqualTo(new FretePorTabela().calcular("20040020", itens).opcoes());
        // marcada como da reserva: o FreteService não a guarda
        assertThat(cotacao.daReserva()).isTrue();
    }

    @Test
    void tokenRecusadoTambemUsaATabelaDeReserva() {
        status = 401;
        resposta = "{\"message\": \"Unauthenticated.\"}";

        assertThat(cliente().calcular("01310100", itens).opcoes()).extracting(OpcaoDeFrete::nome).containsExactly("PAC", "SEDEX");
    }
}
