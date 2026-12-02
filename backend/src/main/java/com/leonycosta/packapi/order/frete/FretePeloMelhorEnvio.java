package com.leonycosta.packapi.order.frete;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

// Cotação de frete pela API do Melhor Envio (https://docs.menv.io), sem biblioteca própria: um POST com o token.
//
// Manda o CEP de origem (de onde a loja envia), o de destino e cada peça com a embalagem do produto; o Melhor Envio
// monta o pacote e devolve o preço e o prazo de cada serviço (PAC, SEDEX, Jadlog...). Os serviços que não atendem
// o CEP ou o tamanho voltam com "error" e ficam de fora.
//
// Se o Melhor Envio não responder (fora do ar, token vencido, tempo esgotado), a cotação cai na tabela de reserva,
// para a loja não parar de vender; o motivo fica no log, e a cotação vai marcada como da reserva (não é guardada). Tempo curto (5 s), como o do e-mail: no Cloud Run, a CPU
// só fica ligada durante a requisição, e o cliente está esperando.
public class FretePeloMelhorEnvio implements CalculadoraDeFrete {

    private static final Logger LOG = LoggerFactory.getLogger(FretePeloMelhorEnvio.class);
    private static final BigDecimal MIL = BigDecimal.valueOf(1000);

    private final String url;
    private final String token;
    private final String cepOrigem;
    private final String servicos;
    private final String userAgent;
    private final CalculadoraDeFrete reserva;
    private final RestClient http;

    public FretePeloMelhorEnvio(String url, String token, String cepOrigem, String servicos, String userAgent,
                                CalculadoraDeFrete reserva) {
        this.url = url.replaceAll("/+$", "") + "/api/v2/me/shipment/calculate";
        this.token = token;
        this.cepOrigem = cepOrigem;
        this.servicos = servicos;
        this.userAgent = userAgent;
        this.reserva = reserva;
        SimpleClientHttpRequestFactory tempos = new SimpleClientHttpRequestFactory();
        tempos.setConnectTimeout(Duration.ofSeconds(5));
        tempos.setReadTimeout(Duration.ofSeconds(5));
        this.http = RestClient.builder().requestFactory(tempos).build();
    }

    @Override
    public Cotacao calcular(String cep, List<ItemDoFrete> itens) {
        try {
            Servico[] resposta = http.post()
                    .uri(url)
                    .header("Authorization", "Bearer " + token)
                    // o Melhor Envio pede o nome da aplicação (e um contato técnico) no User-Agent
                    .header("User-Agent", userAgent)
                    .accept(MediaType.APPLICATION_JSON)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(corpo(cep, itens))
                    .retrieve()
                    .body(Servico[].class);
            List<OpcaoDeFrete> opcoes = resposta == null ? List.of() : List.of(resposta).stream()
                    .filter(Servico::disponivel)
                    .map(Servico::opcao)
                    .sorted(Comparator.comparing(OpcaoDeFrete::preco))
                    .toList();
            if (opcoes.isEmpty()) {
                // nenhum serviço atende (ex.: CEP que não existe): o cliente vê a mensagem do FreteService
                LOG.info("Melhor Envio: nenhum serviço para o CEP {}", cep.substring(0, 5) + "-***");
            }
            return new Cotacao(opcoes, false);
        } catch (Exception e) {
            LOG.warn("Melhor Envio não respondeu, frete pela tabela de reserva: {}", e.getMessage());
            return new Cotacao(reserva.calcular(cep, itens).opcoes(), true);
        }
    }

    private Map<String, Object> corpo(String cep, List<ItemDoFrete> itens) {
        List<Map<String, Object>> produtos = itens.stream().map(i -> Map.<String, Object>of(
                "id", i.produtoId().toString(),
                "width", i.larguraCm(),
                "height", i.alturaCm(),
                "length", i.comprimentoCm(),
                // o Melhor Envio usa quilos
                "weight", BigDecimal.valueOf(i.pesoGramas()).divide(MIL, 3, RoundingMode.HALF_UP),
                "insurance_value", i.valorUnitario(),
                "quantity", i.quantidade())).toList();
        return Map.of(
                "from", Map.of("postal_code", cepOrigem),
                "to", Map.of("postal_code", cep),
                "products", produtos,
                "options", Map.of("receipt", false, "own_hand", false),
                "services", servicos);
    }

    // Um serviço na resposta do Melhor Envio. custom_*: o preço e o prazo com os ajustes da conta (margem, dias a
    // mais), quando existem
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Servico(Integer id, String name, String price, @JsonProperty("custom_price") String customPrice,
                   @JsonProperty("delivery_time") Integer deliveryTime,
                   @JsonProperty("custom_delivery_time") Integer customDeliveryTime,
                   Empresa company, String error) {

        boolean disponivel() {
            return error == null && id != null && name != null && (price != null || customPrice != null)
                    && (deliveryTime != null || customDeliveryTime != null);
        }

        OpcaoDeFrete opcao() {
            BigDecimal preco = new BigDecimal(customPrice != null ? customPrice : price).setScale(2, RoundingMode.HALF_UP);
            int prazo = customDeliveryTime != null ? customDeliveryTime : deliveryTime;
            return new OpcaoDeFrete(String.valueOf(id), name, company == null ? "" : company.name(), preco, prazo);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Empresa(String name) {
    }
}
