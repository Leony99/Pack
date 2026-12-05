package com.leonycosta.packapi.order.order;

import com.leonycosta.packapi.cart.cart_item.CartItemRepository;
import com.leonycosta.packapi.exception.BusinessException;
import com.leonycosta.packapi.support.AoMesmoTempo;
import com.leonycosta.packapi.support.IntegrationTest;
import com.leonycosta.packapi.support.Resposta;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;

// Checkout: carrinho → pedido. Snapshot de preço e endereço, cupons, estoque e rollback.
class CheckoutTest extends IntegrationTest {

    @Autowired
    OrderService orderService;

    @Autowired
    CartItemRepository cartItemRepository;

    // ------------------------------------------------------------------ o caminho feliz

    @Test
    void checkoutCalculaOTotalELimpaOCarrinho() {
        Cliente ana = novoCliente();
        String endereco = novoEndereco(ana);
        colocarNoCarrinho(ana, novaVariante(110, 10), 2);

        Resposta pedido = checkout(ana, endereco).esperar(201);

        assertThat(pedido.decimal("$.total")).isEqualByComparingTo("220");
        assertThat(pedido.str("$.status")).isEqualTo("AGUARDANDO_PAGAMENTO");
        assertThat(get(ana.carrinho(), ana.token()).tamanho("$.itens")).isZero();
    }

    @Test
    void checkoutBaixaOEstoqueERegistraOMovimento() {
        Variante v = novaVariante(50, 10);

        novoPedido(v, 3);

        assertThat(estoque(v)).isEqualTo(7);
        Resposta movimentos = get("/variants/" + v.id() + "/movements", admin()).esperar(200);
        assertThat(movimentos.lista("$.itens[*].tipoMovimentacao")).containsExactly("SAIDA");
    }

    @Test
    void listarOsPropriosPedidos() {
        Cliente ana = novoCliente();
        String endereco = novoEndereco(ana);
        Variante v = novaVariante(50, 10);
        for (int i = 0; i < 2; i++) {
            colocarNoCarrinho(ana, v, 1);
            checkout(ana, endereco).esperar(201);
        }

        assertThat(get("/customers/" + ana.id() + "/orders", ana.token()).esperar(200).tamanho("$.itens")).isEqualTo(2);
    }

    // ------------------------------------------------------------------ snapshot: o pedido guarda o momento da compra

    @Test
    void pedidoGuardaOPrecoDoMomentoDaCompra() {
        Variante v = novaVariante(110, 10);
        Pedido p = novoPedido(v, 2);

        // depois da compra, o preço do produto sobe
        put("/products/" + v.produtoId(), corpo("nome", "Produto " + unico(), "preco", 150), admin()).esperar(200);

        Resposta pedido = get("/orders/" + p.id(), p.cliente().token()).esperar(200);
        assertThat(pedido.decimal("$.itens[0].precoUnit")).isEqualByComparingTo("110");
        assertThat(pedido.decimal("$.total")).isEqualByComparingTo("220");
    }

    @Test
    void pedidoGuardaOEnderecoDoMomentoDaCompra() {
        Cliente ana = novoCliente();
        String endereco = novoEndereco(ana);
        colocarNoCarrinho(ana, novaVariante(50, 10), 1);
        String pedido = checkout(ana, endereco).esperar(201).str("$.id");

        // a Ana muda o endereço depois de comprar
        put("/customers/" + ana.id() + "/addresses/" + endereco, corpo("cep", "99999-999", "rua", "Nova",
                "numero", "9", "bairro", "Centro", "cidade", "Rio de Janeiro", "estado", "RJ"), ana.token()).esperar(200);

        assertThat(get("/orders/" + pedido, ana.token()).str("$.enderecoCep")).isEqualTo("20040-020");
    }

    // ------------------------------------------------------------------ o que impede o checkout

    @Test
    void carrinhoVazio() {
        Cliente ana = novoCliente();

        checkout(ana, novoEndereco(ana)).esperar(422);
    }

    @Test
    void itemComQuantidadeNegativaNoCarrinhoNaoPassa() {
        // a API já não deixa isso acontecer; aqui o banco é alterado direto, para testar a defesa do checkout
        Cliente ana = novoCliente();
        Variante v = novaVariante(100, 10);
        colocarNoCarrinho(ana, v, 1);
        var item = cartItemRepository.findById(UUID.fromString(get(ana.carrinho(), ana.token()).str("$.itens[0].id")))
                .orElseThrow();
        item.setQuantidade(-5);
        cartItemRepository.save(item);

        checkout(ana, novoEndereco(ana)).esperar(422);

        assertThat(estoque(v)).isEqualTo(10);
        assertThat(get("/customers/" + ana.id() + "/orders", ana.token()).tamanho("$.itens")).isZero();
    }

    @Test
    void enderecoDeOutroCliente() {
        Cliente bruno = novoCliente();
        String enderecoDaAna = novoEndereco(novoCliente());
        colocarNoCarrinho(bruno, novaVariante(50, 10), 1);

        checkout(bruno, enderecoDaAna).esperar(422);
    }

    @Test
    void segundoClienteNaoLevaEstoqueQueJaAcabou() {
        Variante v = novaVariante(50, 3);
        Cliente ana = novoCliente();
        Cliente bruno = novoCliente();
        String enderecoDaAna = novoEndereco(ana);
        String enderecoDoBruno = novoEndereco(bruno);
        colocarNoCarrinho(ana, v, 2);
        colocarNoCarrinho(bruno, v, 2);

        checkout(ana, enderecoDaAna).esperar(201);   // sobra 1
        checkout(bruno, enderecoDoBruno).esperar(422);

        assertThat(estoque(v)).isEqualTo(1);
        // o carrinho do Bruno não é apagado: ele pode diminuir a quantidade e tentar de novo
        assertThat(get(bruno.carrinho(), bruno.token()).tamanho("$.itens")).isEqualTo(1);
    }

    // Dois clientes clicam em "finalizar" no mesmo instante pelo último item.
    // Repete algumas vezes porque a disputa depende do tempo: numa rodada pode não haver choque.
    // O checkout é chamado direto no OrderService (sem HTTP), uma thread por cliente.
    @RepeatedTest(value = 5, name = "rodada {currentRepetition} de {totalRepetitions}")
    void doisCheckoutsAoMesmoTempoPeloUltimoItem() throws Exception {
        Variante v = novaVariante(50, 1);
        List<Callable<Boolean>> compras = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            Cliente c = novoCliente();
            String endereco = novoEndereco(c);
            colocarNoCarrinho(c, v, 1);
            compras.add(() -> tentarCheckout(c, endereco));
        }

        List<Boolean> resultados = AoMesmoTempo.executar(compras);

        assertThat(resultados).as("só uma das duas compras pode passar").containsOnlyOnce(true);
        assertThat(estoque(v)).isZero();
    }

    @Test
    void cincoClientesDisputandoTresUnidades() throws Exception {
        Variante v = novaVariante(50, 3);
        List<Callable<Boolean>> compras = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Cliente c = novoCliente();
            String endereco = novoEndereco(c);
            colocarNoCarrinho(c, v, 1);
            compras.add(() -> tentarCheckout(c, endereco));
        }

        List<Boolean> resultados = AoMesmoTempo.executar(compras);

        assertThat(resultados).filteredOn(passou -> passou).hasSize(3);
        assertThat(estoque(v)).isZero();
    }

    @Test
    void pedidosComOsMesmosItensEmOrdemDiferenteNaoTravam() throws Exception {
        // a Ana coloca A e depois B no carrinho; o Bruno coloca B e depois A.
        // Se cada um travasse o estoque na ordem do próprio carrinho, um esperaria o outro (deadlock).
        Variante a = novaVariante(50, 10);
        Variante b = novaVariante(50, 10);
        Cliente ana = novoCliente();
        Cliente bruno = novoCliente();
        String enderecoDaAna = novoEndereco(ana);
        String enderecoDoBruno = novoEndereco(bruno);
        colocarNoCarrinho(ana, a, 1);
        colocarNoCarrinho(ana, b, 1);
        colocarNoCarrinho(bruno, b, 1);
        colocarNoCarrinho(bruno, a, 1);

        List<Boolean> resultados = AoMesmoTempo.executar(List.of(
                () -> tentarCheckout(ana, enderecoDaAna),
                () -> tentarCheckout(bruno, enderecoDoBruno)));

        assertThat(resultados).containsExactly(true, true);
        assertThat(estoque(a)).isEqualTo(8);
        assertThat(estoque(b)).isEqualTo(8);
    }

    // Duplo clique em "finalizar": o mesmo carrinho não pode virar dois pedidos, e ninguém recebe 500.
    // O segundo checkout espera a trava do carrinho e o encontra vazio (BusinessException → 422).
    @RepeatedTest(value = 3, name = "rodada {currentRepetition} de {totalRepetitions}")
    void cincoCheckoutsDoMesmoCarrinhoAoMesmoTempoViramUmPedido() throws Exception {
        Variante v = novaVariante(50, 10);
        Cliente ana = novoCliente();
        String endereco = novoEndereco(ana);
        colocarNoCarrinho(ana, v, 2);
        List<Callable<Boolean>> cliques = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            cliques.add(() -> tentarCheckout(ana, endereco));
        }

        List<Boolean> resultados = AoMesmoTempo.executar(cliques);

        assertThat(resultados).containsOnlyOnce(true);
        assertThat(estoque(v)).isEqualTo(8);
        assertThat(get("/customers/" + ana.id() + "/orders", ana.token()).tamanho("$.itens")).isEqualTo(1);
    }

    private boolean tentarCheckout(Cliente c, String enderecoId) {
        try {
            orderService.checkout(UUID.fromString(c.id()), new OrderRequest(UUID.fromString(enderecoId),
                    "1", null, null, null));
            return true;
        } catch (BusinessException semEstoque) {
            return false;
        }
    }

    // ------------------------------------------------------------------ cupons

    @Test
    void cupomPercentual() {
        String codigo = novoCupom("10", "PERCENTUAL");
        Cliente ana = novoCliente();
        colocarNoCarrinho(ana, novaVariante(100, 10), 2);

        Resposta r = post("/customers/" + ana.id() + "/orders",
                corpo("frete", "1", "addressId", novoEndereco(ana), "codigoCupom", codigo), ana.token()).esperar(201);

        assertThat(r.decimal("$.total")).isEqualByComparingTo("180");
    }

    @Test
    void cupomFixoMaiorQueOPedidoDeixaOTotalEmZero() {
        String codigo = novoCupom("500", "FIXO");
        Cliente ana = novoCliente();
        // acima de R$ 200 em produtos, o PAC é grátis: o cupom zera o pedido inteiro
        colocarNoCarrinho(ana, novaVariante(250, 10), 1);

        // o código vai em minúsculo: o cupom é encontrado do mesmo jeito
        Resposta r = post("/customers/" + ana.id() + "/orders",
                corpo("frete", "1", "addressId", novoEndereco(ana), "codigoCupom", codigo.toLowerCase()), ana.token()).esperar(201);

        assertThat(r.decimal("$.total")).isEqualByComparingTo("0");
        // nada a receber: o pedido já nasce pago (um pagamento exige no mínimo R$ 0,01) e pode ser enviado
        assertThat(r.str("$.status")).isEqualTo("PAGO");
        post("/orders/" + r.str("$.id") + "/shipment", corpo("transportadora", "Correios"), admin()).esperar(201);
    }

    @Test
    void cupomInexistenteDesfazTudo() {
        Cliente ana = novoCliente();
        Variante v = novaVariante(100, 10);
        colocarNoCarrinho(ana, v, 1);

        post("/customers/" + ana.id() + "/orders", corpo("frete", "1", "addressId", novoEndereco(ana), "codigoCupom", "NAOEXISTE"),
                ana.token()).esperar(404);

        // rollback: o erro aconteceu no meio do checkout, mas nada ficou pela metade
        assertThat(estoque(v)).isEqualTo(10);
        assertThat(get(ana.carrinho(), ana.token()).tamanho("$.itens")).isEqualTo(1);
        assertThat(get("/customers/" + ana.id() + "/orders", ana.token()).tamanho("$.itens")).isZero();
    }

    @Test
    void cincoCuponsErradosBloqueiamOCupomPor15Minutos() {
        Cliente ana = novoCliente();
        String endereco = novoEndereco(ana);
        colocarNoCarrinho(ana, novaVariante(100, 10), 1);
        String valido = novoCupom("10", "PERCENTUAL");

        for (int i = 0; i < 5; i++) {
            post("/customers/" + ana.id() + "/orders", corpo("frete", "1", "addressId", endereco, "codigoCupom", "CHUTE" + i),
                    ana.token()).esperar(404);
        }

        // nem um código certo passa durante o bloqueio, mas a compra sem cupom continua liberada
        post("/customers/" + ana.id() + "/orders", corpo("frete", "1", "addressId", endereco, "codigoCupom", valido), ana.token())
                .esperar(429);
        checkout(ana, endereco).esperar(201);

        // outro cliente não é afetado
        Cliente bia = novoCliente();
        colocarNoCarrinho(bia, novaVariante(100, 10), 1);
        post("/customers/" + bia.id() + "/orders", corpo("frete", "1", "addressId", novoEndereco(bia), "codigoCupom", valido),
                bia.token()).esperar(201);
    }

    @Test
    void cupomComValidadeNoPassado() {
        post("/coupons", corpo("codigo", "VELHO" + unico(), "desconto", 10, "tipo", "PERCENTUAL",
                "validade", "2020-01-01T00:00:00"), admin()).esperar(422);
    }

    @Test
    void cupomComDescontoAbsurdo() {
        post("/coupons", corpo("codigo", "HUGE" + unico(), "desconto", "1e30", "tipo", "FIXO",
                "validade", VALIDADE_FUTURA), admin()).esperar(400);
    }

    @Test
    void cupomPercentualAcimaDe100() {
        post("/coupons", corpo("codigo", "MAIS" + unico(), "desconto", 150, "tipo", "PERCENTUAL",
                "validade", VALIDADE_FUTURA), admin()).esperar(422);
    }

    private String novoCupom(String desconto, String tipo) {
        String codigo = "CUPOM" + unico().toUpperCase();
        post("/coupons", corpo("codigo", codigo, "desconto", desconto, "tipo", tipo, "validade", VALIDADE_FUTURA),
                admin()).esperar(201);
        return codigo;
    }

    // ------------------------------------------------------------------ CPF de quem recebe

    @Test
    void semCpfNaContaNemNoPedidoNaoFecha() {
        Cliente ana = novoClienteSemCpf();
        Variante v = novaVariante(100, 10);
        colocarNoCarrinho(ana, v, 1);

        assertThat(checkout(ana, novoEndereco(ana)).esperar(422).str("$.message")).contains("CPF");
        assertThat(estoque(v)).isEqualTo(10);
    }

    @Test
    void cpfInformadoNoPedidoFicaNaContaENoPedido() {
        Cliente ana = novoClienteSemCpf();
        colocarNoCarrinho(ana, novaVariante(100, 10), 1);
        String cpf = cpfValido();
        String formatado = cpf.substring(0, 3) + "." + cpf.substring(3, 6) + "." + cpf.substring(6, 9) + "-"
                + cpf.substring(9);

        post("/customers/" + ana.id() + "/orders", corpo("frete", "1", "addressId", novoEndereco(ana), "cpf", formatado),
                ana.token()).esperar(201);

        assertThat(get("/customers/" + ana.id(), ana.token()).esperar(200).str("$.cpf")).isEqualTo(cpf);
        // na próxima compra, já vem da conta
        colocarNoCarrinho(ana, novaVariante(100, 10), 1);
        checkout(ana, novoEndereco(ana)).esperar(201);
    }

    @Test
    void cpfInvalidoNoPedidoERecusado() {
        Cliente ana = novoClienteSemCpf();
        colocarNoCarrinho(ana, novaVariante(100, 10), 1);

        post("/customers/" + ana.id() + "/orders", corpo("frete", "1", "addressId", novoEndereco(ana),
                "cpf", "123.456.789-00"), ana.token()).esperar(400);
    }
}
