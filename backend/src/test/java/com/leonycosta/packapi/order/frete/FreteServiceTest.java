package com.leonycosta.packapi.order.frete;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

// O que o FreteService guarda: a cotação real fica guardada por 10 minutos; a da tabela de reserva (Melhor Envio
// fora do ar) não, para o próximo cálculo tentar o Melhor Envio de novo. Sem Spring nem banco: cotarItens não
// consulta os produtos.
class FreteServiceTest {

    private final List<ItemDoFrete> itens = List.of(
            new ItemDoFrete(UUID.randomUUID(), 300, 4, 25, 30, new BigDecimal("59.90"), 1));

    // uma calculadora que conta as chamadas e responde como real ou como reserva
    private static final class Contadora implements CalculadoraDeFrete {
        final AtomicInteger chamadas = new AtomicInteger();
        boolean daReserva;

        @Override
        public Cotacao calcular(String cep, List<ItemDoFrete> itens) {
            chamadas.incrementAndGet();
            return new Cotacao(new FretePorTabela().calcular(cep, itens).opcoes(), daReserva);
        }
    }

    @Test
    void cotacaoRealFicaGuardada() {
        Contadora calculadora = new Contadora();
        FreteService frete = new FreteService(calculadora, null, null);

        frete.cotarItens("20040020", itens);
        frete.cotarItens("20040-020", itens);

        assertThat(calculadora.chamadas.get()).isEqualTo(1);
    }

    @Test
    void cotacaoDaReservaNaoFicaGuardada() {
        Contadora calculadora = new Contadora();
        calculadora.daReserva = true;
        FreteService frete = new FreteService(calculadora, null, null);

        frete.cotarItens("20040020", itens);
        // o Melhor Envio voltou: o próximo cálculo pergunta de novo e guarda
        calculadora.daReserva = false;
        frete.cotarItens("20040020", itens);
        frete.cotarItens("20040020", itens);

        assertThat(calculadora.chamadas.get()).isEqualTo(2);
    }
}
