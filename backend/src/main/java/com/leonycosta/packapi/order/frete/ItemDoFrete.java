package com.leonycosta.packapi.order.frete;

import java.math.BigDecimal;
import java.util.UUID;

// Uma peça do pacote, com a embalagem do produto (peso e medidas) e o valor, que vira o valor do seguro
public record ItemDoFrete(UUID produtoId, int pesoGramas, int alturaCm, int larguraCm, int comprimentoCm,
                          BigDecimal valorUnitario, int quantidade) {
}
