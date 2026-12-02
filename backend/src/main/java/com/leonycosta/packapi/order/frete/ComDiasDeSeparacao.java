package com.leonycosta.packapi.order.frete;

import java.util.List;

// Soma ao prazo de cada opção os dias úteis que a loja leva para separar e postar o pedido (FRETE_DIAS_SEPARACAO).
// O Melhor Envio devolve só o tempo da transportadora, da postagem à entrega; sem isso, o cliente veria um prazo
// menor que o real. Envolve a calculadora inteira, então vale também para a tabela de reserva.
public class ComDiasDeSeparacao implements CalculadoraDeFrete {

    private final CalculadoraDeFrete calculadora;
    private final int dias;

    public ComDiasDeSeparacao(CalculadoraDeFrete calculadora, int dias) {
        if (dias < 0 || dias > 30) {
            throw new IllegalStateException("FRETE_DIAS_SEPARACAO inválido: use de 0 a 30 dias");
        }
        this.calculadora = calculadora;
        this.dias = dias;
    }

    @Override
    public Cotacao calcular(String cep, List<ItemDoFrete> itens) {
        Cotacao cotacao = calculadora.calcular(cep, itens);
        List<OpcaoDeFrete> opcoes = cotacao.opcoes().stream()
                .map(o -> new OpcaoDeFrete(o.id(), o.nome(), o.transportadora(), o.preco(), o.prazoDias() + dias))
                .toList();
        return new Cotacao(opcoes, cotacao.daReserva());
    }
}
