package com.leonycosta.packapi.email;

import com.leonycosta.packapi.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// O cliente recebe um e-mail quando o pedido nasce e a cada mudança de status, só depois de o banco gravar
class EmailsDoPedidoTest extends IntegrationTest {

    @Autowired
    private EnvioDeEmail envio;

    // Só os e-mails do pedido (o cadastro também manda o de boas-vindas)
    private List<Email> emails(Cliente c) {
        return ((EnvioNoLog) envio).enviadosPara(c.email()).stream()
                .filter(e -> e.assunto().contains("pedido")).toList();
    }

    @Test
    void pedidoNovoMandaOResumo() {
        Variante v = novaVariante(100, 5);
        Pedido p = novoPedido(v, 2);

        List<Email> recebidos = emails(p.cliente());
        assertThat(recebidos).hasSize(1);
        Email e = recebidos.getFirst();
        assertThat(e.assunto()).contains("Pedido recebido").contains("#" + p.id().substring(0, 8).toUpperCase());
        assertThat(e.texto()).contains("2 × Produto").contains("TOTAL").contains("/conta/pedidos/" + p.id());
    }

    @Test
    void pagamentoAprovadoAvisaOCliente() {
        Variante v = novaVariante(80, 5);
        Pedido p = novoPedidoPago(v);

        assertThat(emails(p.cliente())).extracting(e -> e.assunto())
                .anyMatch(a -> a.contains("Pedido recebido"))
                .anyMatch(a -> a.contains("Pagamento aprovado"));
    }

    @Test
    void envioMandaORastreio() {
        Variante v = novaVariante(80, 5);
        Pedido p = novoPedidoPago(v);
        String envioId = post("/orders/" + p.id() + "/shipment",
                corpo("transportadora", "Correios", "codigoRastreio", "BR123456789BR"), admin()).esperar(201).str("$.id");
        patch("/shipments/" + envioId + "/status?status=DESPACHADO", admin()).esperar(200);

        Email enviado = emails(p.cliente()).getLast();
        assertThat(enviado.assunto()).contains("Pedido enviado");
        assertThat(enviado.texto()).contains("BR123456789BR").contains("Correios");
    }

    @Test
    void cancelamentoAvisaOCliente() {
        Variante v = novaVariante(80, 5);
        Pedido p = novoPedido(v, 1);
        post("/orders/" + p.id() + "/cancelar", null, p.cliente().token()).esperar(200);

        assertThat(emails(p.cliente()).getLast().assunto()).contains("Pedido cancelado");
    }

    @Test
    void checkoutQueFalhaNaoMandaEmail() {
        Variante v = novaVariante(80, 1);
        Cliente c = novoCliente();
        String endereco = novoEndereco(c);
        colocarNoCarrinho(c, v, 1);
        // outro cliente leva a última unidade antes
        novoPedido(v, 1);

        checkout(c, endereco).esperar(422);
        assertThat(emails(c)).isEmpty();
    }
}
