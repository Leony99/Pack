package com.leonycosta.packapi.order.frete;

import java.math.BigDecimal;

// Uma opção de entrega para o CEP.
// id: o código do serviço no Melhor Envio (1 = PAC, 2 = SEDEX, 3 = Jadlog .Package...), que o checkout devolve
// para dizer qual foi escolhida. preco: já com o frete grátis aplicado (a opção mais barata, acima de R$ 200).
public record OpcaoDeFrete(String id, String nome, String transportadora, BigDecimal preco, int prazoDias) {

    OpcaoDeFrete comPreco(BigDecimal novoPreco) {
        return new OpcaoDeFrete(id, nome, transportadora, novoPreco, prazoDias);
    }
}
