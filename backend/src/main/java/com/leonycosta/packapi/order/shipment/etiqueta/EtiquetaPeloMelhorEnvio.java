package com.leonycosta.packapi.order.shipment.etiqueta;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.leonycosta.packapi.exception.BusinessException;
import com.leonycosta.packapi.order.frete.ItemDoFrete;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

// Etiquetas pela API do Melhor Envio (https://docs.menv.io), sem biblioteca própria, com o mesmo token da cotação.
//
// Comprar uma etiqueta são quatro chamadas:
//   1. cotação de novo, só do serviço escolhido no checkout: o Melhor Envio devolve os pacotes que monta com as peças
//      (Correios aceita um volume por etiqueta, então um pedido que não cabe numa caixa vira duas etiquetas);
//   2. uma etiqueta no carrinho do Melhor Envio para cada pacote, com remetente, destinatário, peças e medidas.
//      Sem nota fiscal (non_commercial): vai com a declaração de conteúdo, que pede o CPF de quem envia e de quem recebe;
//   3. a compra, com o saldo da carteira. Sem saldo, o Melhor Envio recusa, e a mensagem dele vai para a equipe;
//   4. a geração do PDF (o Melhor Envio termina sozinho, em segundos; o link para imprimir sai depois).
//
// O rastreio é consultado pela situação de cada etiqueta (ver RastreioDasEtiquetas): o aviso automático (webhook) do
// Melhor Envio só funciona para aplicativos com login OAuth, cujo token vence a cada 30 dias.
public class EtiquetaPeloMelhorEnvio implements EmissorDeEtiqueta {

    private static final Logger LOG = LoggerFactory.getLogger(EtiquetaPeloMelhorEnvio.class);
    private static final BigDecimal MIL = BigDecimal.valueOf(1000);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient http;
    private final PedidoDaEtiqueta.Pessoa remetente;
    private final String servicos;

    // servicos: os ids que a loja oferece, para achar pelo nome o serviço dos pedidos sem o id guardado
    public EtiquetaPeloMelhorEnvio(String url, String token, String userAgent, PedidoDaEtiqueta.Pessoa remetente,
                                   String servicos) {
        this.remetente = remetente;
        this.servicos = servicos;
        SimpleClientHttpRequestFactory tempos = new SimpleClientHttpRequestFactory();
        tempos.setConnectTimeout(Duration.ofSeconds(5));
        // a equipe está esperando no painel, mas a compra pode demorar mais que a cotação
        tempos.setReadTimeout(Duration.ofSeconds(20));
        this.http = RestClient.builder()
                .baseUrl(url.replaceAll("/+$", ""))
                .requestFactory(tempos)
                .defaultHeader("Authorization", "Bearer " + token)
                // o Melhor Envio pede o nome da aplicação (e um contato técnico) no User-Agent
                .defaultHeader("User-Agent", userAgent)
                .build();
    }

    @Override
    public boolean ativo() {
        return true;
    }

    @Override
    public List<String> comprar(PedidoDaEtiqueta pedido) {
        conferirRemetente();
        Servico servico = cotarOServico(pedido);
        Map<String, PedidoDaEtiqueta.Peca> porId = pedido.pecas().stream()
                .collect(Collectors.toMap(p -> p.id(), Function.identity()));

        List<String> ids = new ArrayList<>();
        try {
            for (Pacote pacote : servico.packages()) {
                ids.add(colocarNoCarrinho(pedido, servico.id(), pacote, porId));
            }
            chamar("/api/v2/me/shipment/checkout", Map.of("orders", ids), JsonNode.class);
        } catch (RuntimeException e) {
            // nada foi comprado: tira do carrinho do Melhor Envio o que entrou, para não ficar etiqueta esquecida lá
            ids.forEach(this::tirarDoCarrinho);
            throw comMensagem(e, "O Melhor Envio não vendeu a etiqueta");
        }
        try {
            chamar("/api/v2/me/shipment/generate", Map.of("orders", ids), JsonNode.class);
        } catch (RuntimeException e) {
            // já está paga: o link para imprimir tenta gerar de novo
            LOG.warn("Etiquetas {} pagas, mas não geradas agora: {}", ids, e.getMessage());
        }
        return ids;
    }

    @Override
    public String linkParaImprimir(List<String> ids) {
        try {
            // gerar de novo não cobra nada; garante o PDF se a geração da compra falhou
            chamar("/api/v2/me/shipment/generate", Map.of("orders", ids), JsonNode.class);
        } catch (RuntimeException e) {
            LOG.info("Geração das etiquetas {} antes de imprimir: {}", ids, e.getMessage());
        }
        try {
            JsonNode resposta = chamar("/api/v2/me/shipment/print", Map.of("orders", ids, "mode", "public"),
                    JsonNode.class);
            String url = resposta == null ? null : resposta.path("url").asString(null);
            if (url == null || !url.startsWith("https://")) {
                throw new BusinessException("O Melhor Envio ainda não liberou a etiqueta para imprimir. "
                        + "Tente de novo em instantes");
            }
            return url;
        } catch (BusinessException e) {
            throw e;
        } catch (RuntimeException e) {
            throw comMensagem(e, "O Melhor Envio não liberou a etiqueta para imprimir");
        }
    }

    @Override
    public List<SituacaoDaEtiqueta> situacao(List<String> ids) {
        JsonNode resposta;
        try {
            resposta = chamar("/api/v2/me/shipment/tracking", Map.of("orders", ids), JsonNode.class);
        } catch (RuntimeException e) {
            throw comMensagem(e, "O Melhor Envio não respondeu ao rastreio");
        }
        List<SituacaoDaEtiqueta> situacoes = new ArrayList<>();
        for (String id : ids) {
            JsonNode etiqueta = resposta == null ? null : resposta.get(id);
            if (etiqueta == null || !etiqueta.isObject()) continue;
            String rastreio = etiqueta.path("tracking").asString(null);
            situacoes.add(new SituacaoDaEtiqueta(id, etiqueta.path("status").asString(null),
                    rastreio == null || rastreio.isBlank() ? null : rastreio));
        }
        return situacoes;
    }

    @Override
    public void cancelar(List<String> ids) {
        for (String id : ids) {
            JsonNode resposta;
            try {
                resposta = chamar("/api/v2/me/shipment/cancel", Map.of("order", Map.of(
                        "id", id, "reason_id", "2", "description", "Pedido cancelado pela loja")), JsonNode.class);
            } catch (RuntimeException e) {
                throw comMensagem(e, "Não foi possível cancelar a etiqueta no Melhor Envio (já foi postada?)");
            }
            // a resposta vem 200 mesmo quando não cancela: só vale com "canceled": true na etiqueta
            // (o reembolso na carteira sai depois, com o status "pending")
            JsonNode etiqueta = resposta == null ? null : resposta.get(id);
            if (etiqueta == null || !etiqueta.path("canceled").asBoolean(false)) {
                String motivo = etiqueta == null ? null : etiqueta.path("message").asString(null);
                throw new BusinessException("O Melhor Envio não cancelou a etiqueta"
                        + (motivo != null && !motivo.isBlank() ? ": " + motivo : " (já foi postada?)"));
            }
        }
    }

    // ------------------------------------------------------------------ compra

    private Servico cotarOServico(PedidoDaEtiqueta pedido) {
        List<Map<String, Object>> produtos = pedido.pecas().stream().map(p -> {
            ItemDoFrete i = p.item();
            return Map.<String, Object>of(
                    "id", p.id(),
                    "width", i.larguraCm(),
                    "height", i.alturaCm(),
                    "length", i.comprimentoCm(),
                    "weight", quilos(i.pesoGramas()),
                    "insurance_value", i.valorUnitario(),
                    "quantity", i.quantidade());
        }).toList();
        Servico[] cotados;
        try {
            JsonNode resposta = chamar("/api/v2/me/shipment/calculate", Map.of(
                    "from", Map.of("postal_code", remetente.cep()),
                    "to", Map.of("postal_code", pedido.destinatario().cep()),
                    "products", produtos,
                    "options", Map.of("receipt", false, "own_hand", false),
                    "services", pedido.servicoId() != null ? pedido.servicoId() : servicos), JsonNode.class);
            // com um serviço só, o Melhor Envio responde o objeto dele; com vários, a lista
            cotados = resposta == null ? null
                    : resposta.isObject() ? new Servico[] {JSON.treeToValue(resposta, Servico.class)}
                    : JSON.treeToValue(resposta, Servico[].class);
        } catch (RuntimeException e) {
            throw comMensagem(e, "O Melhor Envio não respondeu à cotação da etiqueta");
        }
        Servico servico = cotados == null ? null : List.of(cotados).stream()
                .filter(s -> pedido.servicoId() != null
                        ? pedido.servicoId().equals(String.valueOf(s.id()))
                        : s.name() != null && s.name().equalsIgnoreCase(pedido.servicoNome())
                                && s.company() != null && s.company().name() != null
                                && s.company().name().equalsIgnoreCase(pedido.transportadora()))
                .findFirst().orElse(null);
        if (servico == null || servico.error() != null || servico.id() == null || servico.packages() == null
                || servico.packages().isEmpty()) {
            throw new BusinessException("O " + pedido.servicoNome() + " não está disponível para este endereço agora"
                    + (servico != null && servico.error() != null ? " (" + servico.error() + ")" : "")
                    + ". Compre a etiqueta no site do Melhor Envio e registre o envio com o rastreio");
        }
        return servico;
    }

    private String colocarNoCarrinho(PedidoDaEtiqueta pedido, int servico, Pacote pacote,
                                     Map<String, PedidoDaEtiqueta.Peca> porId) {
        // as peças deste pacote, com a quantidade que o Melhor Envio pôs nele (sem a lista, todas)
        Map<PedidoDaEtiqueta.Peca, Integer> pecas = new LinkedHashMap<>();
        if (pacote.products() == null || pacote.products().isEmpty()) {
            pedido.pecas().forEach(p -> pecas.put(p, p.item().quantidade()));
        } else {
            for (ProdutoNoPacote p : pacote.products()) {
                PedidoDaEtiqueta.Peca peca = porId.get(p.id());
                if (peca != null) pecas.merge(peca, p.quantity() == null ? 1 : p.quantity(), (a, b) -> a + b);
            }
        }
        BigDecimal valor = pecas.entrySet().stream()
                .map(e -> e.getKey().item().valorUnitario().multiply(BigDecimal.valueOf(e.getValue())))
                .reduce(BigDecimal.ZERO, (a, b) -> a.add(b));

        Map<String, Object> corpo = new HashMap<>();
        corpo.put("service", servico);
        corpo.put("from", pessoa(remetente));
        corpo.put("to", pessoa(pedido.destinatario()));
        corpo.put("products", pecas.entrySet().stream().map(e -> Map.<String, Object>of(
                "name", e.getKey().nome(),
                "quantity", e.getValue(),
                "unitary_value", e.getKey().item().valorUnitario())).toList());
        corpo.put("volumes", List.of(Map.of(
                "height", pacote.dimensions().height(),
                "width", pacote.dimensions().width(),
                "length", pacote.dimensions().length(),
                "weight", pacote.weight())));
        corpo.put("options", Map.of(
                "insurance_value", valor.setScale(2, RoundingMode.HALF_UP),
                "receipt", false,
                "own_hand", false,
                "reverse", false,
                // sem nota fiscal: vai com a declaração de conteúdo
                "non_commercial", true,
                // aparece no painel do Melhor Envio, para achar a etiqueta de cada pedido
                "tags", List.of(Map.of("tag", "PACK " + pedido.pedidoId().toString().substring(0, 8).toUpperCase()))));
        JsonNode criada = chamar("/api/v2/me/cart", corpo, JsonNode.class);
        String id = criada == null ? null : criada.path("id").asString(null);
        if (id == null) {
            throw new BusinessException("O Melhor Envio não devolveu a etiqueta criada");
        }
        return id;
    }

    private void tirarDoCarrinho(String id) {
        try {
            http.delete().uri("/api/v2/me/cart/{id}", id).retrieve().toBodilessEntity();
        } catch (RuntimeException e) {
            LOG.warn("Etiqueta {} ficou no carrinho do Melhor Envio: {}", id, e.getMessage());
        }
    }

    // CPF vai em "document"; CNPJ em "company_document" (quando a loja abrir com CNPJ)
    private static Map<String, Object> pessoa(PedidoDaEtiqueta.Pessoa p) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", p.nome());
        m.put("phone", p.telefone() == null ? "" : p.telefone().replaceAll("[^0-9]", ""));
        if (p.email() != null) m.put("email", p.email());
        if (p.documento() != null && p.documento().length() == 14) {
            m.put("company_document", p.documento());
        } else {
            m.put("document", p.documento());
        }
        m.put("address", p.rua());
        m.put("number", p.numero());
        m.put("complement", p.complemento() == null ? "" : p.complemento());
        m.put("district", p.bairro() == null ? "" : p.bairro());
        m.put("city", p.cidade());
        m.put("state_abbr", p.uf());
        m.put("country_id", "BR");
        m.put("postal_code", p.cep());
        return m;
    }

    private void conferirRemetente() {
        PedidoDaEtiqueta.Pessoa r = remetente;
        if (vazio(r.nome()) || vazio(r.documento()) || vazio(r.telefone()) || vazio(r.rua()) || vazio(r.numero())
                || vazio(r.bairro()) || vazio(r.cidade()) || vazio(r.uf()) || vazio(r.cep())) {
            throw new BusinessException("Faltam os dados do remetente (as variáveis REMETENTE_*): "
                    + "a etiqueta não sai sem eles");
        }
    }

    private static boolean vazio(String texto) {
        return texto == null || texto.isBlank();
    }

    private static BigDecimal quilos(int gramas) {
        return BigDecimal.valueOf(gramas).divide(MIL, 3, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ HTTP

    private <T> T chamar(String caminho, Object corpo, Class<T> tipo) {
        return http.post()
                .uri(caminho)
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .body(corpo)
                .retrieve()
                .body(tipo);
    }

    // A mensagem do Melhor Envio (ex.: "Saldo insuficiente"), para a equipe saber o que fazer. Os erros de campo
    // vêm em "errors": {"campo": ["mensagem"]}
    private static BusinessException comMensagem(RuntimeException e, String contexto) {
        if (e instanceof BusinessException b) return b;
        String detalhe = null;
        if (e instanceof RestClientResponseException r) {
            try {
                JsonNode erro = JSON.readTree(r.getResponseBodyAsString());
                detalhe = erro.path("message").asString(null);
                // algumas recusas vêm em "error" (ex.: "O remetente e o destinatário não podem ser iguais.")
                if ((detalhe == null || detalhe.isBlank()) && erro.path("error").isString()) {
                    detalhe = erro.path("error").asString();
                }
                JsonNode campos = erro.path("errors");
                if (campos.isObject()) {
                    List<String> mensagens = new ArrayList<>();
                    campos.forEach(lista -> lista.forEach(m -> mensagens.add(m.asString())));
                    if (!mensagens.isEmpty()) detalhe = String.join("; ", mensagens);
                }
            } catch (RuntimeException ignorado) {
                // resposta que não é JSON: fica só o contexto
            }
        }
        LOG.warn("{}: {}", contexto, e.getMessage());
        return new BusinessException(contexto + (detalhe == null || detalhe.isBlank() ? "" : ": " + detalhe));
    }

    // ------------------------------------------------------------------ respostas do Melhor Envio

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Servico(Integer id, String name, Empresa company, String error, List<Pacote> packages) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Empresa(String name) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Pacote(Medidas dimensions, BigDecimal weight, List<ProdutoNoPacote> products) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Medidas(BigDecimal height, BigDecimal width, BigDecimal length) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ProdutoNoPacote(String id, Integer quantity) {
    }
}
