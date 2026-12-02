package com.leonycosta.packapi.order.frete;

import java.util.List;

// O resultado de uma CalculadoraDeFrete: as opções e se elas vieram da tabela de reserva, porque o Melhor Envio não
// respondeu. A cotação da reserva não é guardada pelo FreteService: o próximo cálculo tenta o Melhor Envio de novo,
// e a loja volta ao preço real assim que ele voltar.
public record Cotacao(List<OpcaoDeFrete> opcoes, boolean daReserva) {
}
