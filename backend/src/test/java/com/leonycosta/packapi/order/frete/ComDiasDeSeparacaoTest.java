package com.leonycosta.packapi.order.frete;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ComDiasDeSeparacaoTest {

    private final List<ItemDoFrete> itens = List.of(
            new ItemDoFrete(UUID.randomUUID(), 300, 4, 25, 30, new BigDecimal("59.90"), 1));

    @Test
    void somaOsDiasAoPrazoDeCadaOpcaoSemMudarOPreco() {
        CalculadoraDeFrete base = (cep, i) -> new Cotacao(List.of(
                new OpcaoDeFrete("1", "PAC", "Correios", new BigDecimal("19.34"), 6),
                new OpcaoDeFrete("2", "SEDEX", "Correios", new BigDecimal("29.79"), 2)), false);

        Cotacao cotacao = new ComDiasDeSeparacao(base, 2).calcular("30140071", itens);

        assertThat(cotacao.opcoes()).containsExactly(
                new OpcaoDeFrete("1", "PAC", "Correios", new BigDecimal("19.34"), 8),
                new OpcaoDeFrete("2", "SEDEX", "Correios", new BigDecimal("29.79"), 4));
        assertThat(cotacao.daReserva()).isFalse();
    }

    @Test
    void mantemAMarcaDaReserva() {
        CalculadoraDeFrete reserva = (cep, i) -> new Cotacao(new FretePorTabela().calcular(cep, i).opcoes(), true);

        assertThat(new ComDiasDeSeparacao(reserva, 2).calcular("30140071", itens).daReserva()).isTrue();
    }

    @Test
    void recusaDiasForaDaFaixa() {
        assertThatThrownBy(() -> new ComDiasDeSeparacao((cep, i) -> null, -1))
                .isInstanceOf(IllegalStateException.class);
    }
}
