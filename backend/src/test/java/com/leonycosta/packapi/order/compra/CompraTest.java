package com.leonycosta.packapi.order.compra;

import com.leonycosta.packapi.support.IntegrationTest;
import com.leonycosta.packapi.support.Resposta;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

// A compra pela loja: o frete (na página do produto, no carrinho e no pedido), a quantidade no carrinho e o cupom
// conferido antes de fechar o pedido.
class CompraTest extends IntegrationTest {

    // ------------------------------------------------------------------ frete

    // Nos testes não há MELHOR_ENVIO_TOKEN: o frete sai da tabela por região (FretePorTabela), com os ids do
    // Melhor Envio (1 = PAC, 2 = SEDEX). O Melhor Envio em si é testado no FretePeloMelhorEnvioTest.
    private Resposta cotar(String cep, String produtoId, int quantidade) {
        return post("/frete", corpo("cep", cep, "itens",
                java.util.List.of(corpo("produtoId", produtoId, "quantidade", quantidade))), null);
    }

    @Test
    void freteEhPublicoEMaisBaratoPertoDeSaoPaulo() {
        String produto = novoProduto(50);
        Resposta sp = cotar("01310-100", produto, 1).esperar(200);
        Resposta norte = cotar("69005000", produto, 1).esperar(200);

        assertThat(sp.lista("$[*].id")).containsExactly("1", "2");
        assertThat(sp.lista("$[*].nome")).containsExactly("PAC", "SEDEX");
        assertThat(sp.str("$[0].transportadora")).isEqualTo("Correios");
        assertThat(sp.decimal("$[0].preco")).isLessThan(norte.decimal("$[0].preco"));
        assertThat(sp.<Integer>ler("$[0].prazoDias")).isLessThan(norte.<Integer>ler("$[0].prazoDias"));
    }

    @Test
    void maisBarataGratisAPartirDe200EmProdutosEAsOutrasCobradas() {
        String produto = novoProduto(100);
        assertThat(cotar("20040020", produto, 1).esperar(200).decimal("$[0].preco")).isPositive();

        Resposta r = cotar("20040020", produto, 2).esperar(200);
        assertThat(r.decimal("$[0].preco")).isEqualByComparingTo("0");
        assertThat(r.decimal("$[1].preco")).isPositive();
    }

    @Test
    void precoDaVarianteContaParaOFreteGratis() {
        String produto = novoProduto(150);
        String variante = post("/products/" + produto + "/variants", corpo("sizeId", novoTamanho(), "colorId", novaCor(),
                "sku", "sku-" + unico(), "quant", 5, "preco", 250), admin()).esperar(201).str("$.id");

        Resposta r = post("/frete", corpo("cep", "20040020", "itens", java.util.List.of(
                corpo("produtoId", produto, "varianteId", variante, "quantidade", 1))), null).esperar(200);
        assertThat(r.decimal("$[0].preco")).isEqualByComparingTo("0");
    }

    @Test
    void freteComCepInvalido() {
        cotar("123", novoProduto(50), 1).esperar(400);
    }

    @Test
    void freteSemPecasOuComProdutoInexistente() {
        post("/frete", corpo("cep", "20040020", "itens", java.util.List.of()), null).esperar(400);
        cotar("20040020", java.util.UUID.randomUUID().toString(), 1).esperar(400);
        cotar("20040020", novoProduto(50), 0).esperar(400);
    }

    @Test
    void pedidoComOpcaoDeEntregaQueNaoExisteERecusado() {
        Cliente ana = novoCliente();
        colocarNoCarrinho(ana, novaVariante(50, 10), 1);

        Resposta r = post("/customers/" + ana.id() + "/orders", corpo("frete", "99", "addressId", novoEndereco(ana)),
                ana.token()).esperar(422);
        assertThat(r.str("$.message")).contains("opção de entrega");
    }

    @Test
    void pedidoSomaOFreteDaTabelaAoTotal() {
        Cliente ana = novoCliente();
        colocarNoCarrinho(ana, novaVariante(50, 10), 1);
        // endereço do teste: CEP 20040-020 (RJ), SEDEX R$ 39,90
        Resposta r = post("/customers/" + ana.id() + "/orders", corpo("frete", "2", "addressId", novoEndereco(ana)),
                ana.token()).esperar(201);

        assertThat(r.str("$.freteTipo")).isEqualTo("SEDEX");
        assertThat(r.str("$.freteTransportadora")).isEqualTo("Correios");
        assertThat(r.decimal("$.fretePreco")).isEqualByComparingTo("39.90");
        assertThat(r.decimal("$.total")).isEqualByComparingTo("89.90");
        // prazo: 3 dias do SEDEX da tabela + 2 de separação (FRETE_DIAS_SEPARACAO)
        assertThat(r.<Integer>ler("$.fretePrazoDias")).isEqualTo(5);
    }

    @Test
    void pedidoComOPrecoDoFreteQueOClienteViuPassa() {
        Cliente ana = novoCliente();
        colocarNoCarrinho(ana, novaVariante(50, 10), 1);

        Resposta r = post("/customers/" + ana.id() + "/orders", corpo("frete", "2", "freteValor",
                new java.math.BigDecimal("39.90"), "addressId", novoEndereco(ana)), ana.token()).esperar(201);

        assertThat(r.decimal("$.fretePreco")).isEqualByComparingTo("39.90");
    }

    @Test
    void pedidoComFreteDiferenteDoQueOClienteViuERecusadoComOPrecoNovo() {
        Cliente ana = novoCliente();
        colocarNoCarrinho(ana, novaVariante(50, 10), 1);
        String endereco = novoEndereco(ana);

        // o cliente viu R$ 29,90, mas o SEDEX para o CEP do endereço custa R$ 39,90
        Resposta r = post("/customers/" + ana.id() + "/orders", corpo("frete", "2", "freteValor",
                new java.math.BigDecimal("29.90"), "addressId", endereco), ana.token()).esperar(422);
        assertThat(r.str("$.message")).isEqualTo("O frete mudou para R$ 39,90. Confira e conclua de novo");

        // nada foi gravado: o carrinho continua lá, e o pedido com o preço novo passa
        post("/customers/" + ana.id() + "/orders", corpo("frete", "2", "freteValor",
                new java.math.BigDecimal("39.90"), "addressId", endereco), ana.token()).esperar(201);
    }

    @Test
    void pedidoSemFreteERecusado() {
        Cliente ana = novoCliente();
        colocarNoCarrinho(ana, novaVariante(50, 10), 1);

        post("/customers/" + ana.id() + "/orders", corpo("addressId", novoEndereco(ana)), ana.token()).esperar(400);
    }

    // ------------------------------------------------------------------ carrinho

    @Test
    void mudaAQuantidadeDeUmItemAteOEstoque() {
        Cliente ana = novoCliente();
        Variante v = novaVariante(30, 3);
        colocarNoCarrinho(ana, v, 1);
        Resposta carrinho = get(ana.carrinho(), ana.token()).esperar(200);
        String item = carrinho.str("$.itens[0].id");
        assertThat(carrinho.str("$.itens[0].produtoId")).isEqualTo(v.produtoId());
        assertThat(carrinho.str("$.itens[0].produtoNome")).isNotBlank();

        assertThat(mudarQuantidade(ana, item, 3).esperar(200).<Integer>ler("$.itens[0].quantidade")).isEqualTo(3);
        mudarQuantidade(ana, item, 4).esperar(422);
        mudarQuantidade(ana, item, 0).esperar(400);
    }

    @Test
    void naoMudaItemDoCarrinhoDeOutro() {
        Cliente ana = novoCliente();
        colocarNoCarrinho(ana, novaVariante(30, 3), 1);
        String item = get(ana.carrinho(), ana.token()).str("$.itens[0].id");
        Cliente bruno = novoCliente();

        // o Bruno usa a rota dele com o item da Ana: não acha
        mudarQuantidade(bruno, item, 2).esperar(404);
    }

    // ------------------------------------------------------------------ cupom

    @Test
    void clienteConfereOCupomAntesDeFechar() {
        String codigo = "CONF" + unico().toUpperCase();
        post("/coupons", corpo("codigo", codigo, "desconto", "10", "tipo", "PERCENTUAL",
                "validade", LocalDateTime.now().plusDays(5).toString()), admin()).esperar(201);
        Cliente ana = novoCliente();

        Resposta r = get("/coupons/validar?codigo=" + codigo.toLowerCase(), ana.token()).esperar(200);

        assertThat(r.str("$.tipo")).isEqualTo("PERCENTUAL");
        get("/coupons/validar?codigo=NAOEXISTE", ana.token()).esperar(404);
    }

    @Test
    void conferirCupomEhSoDoCliente() {
        get("/coupons/validar?codigo=X", null).esperar(401);
        get("/coupons/validar?codigo=X", novoFuncionario("ATENDENTE")).esperar(403);
    }

    @Test
    void cincoCuponsErradosBloqueiamAConferencia() {
        Cliente ana = novoCliente();
        for (int i = 0; i < 5; i++) {
            get("/coupons/validar?codigo=CHUTE" + i, ana.token()).esperar(404);
        }
        get("/coupons/validar?codigo=CHUTE9", ana.token()).esperar(429);
    }

    private Resposta mudarQuantidade(Cliente c, String item, int quantidade) {
        return executar(MockMvcRequestBuilders.patch("/api/v1" + c.carrinho() + "/items/" + item)
                .header("Authorization", "Bearer " + c.token()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantidade\":" + quantidade + "}"));
    }
}
