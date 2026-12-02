package com.leonycosta.packapi.order.frete;

import java.math.BigDecimal;
import java.util.List;

// Frete por tabela, a partir de São Paulo, pela região do CEP de destino (o primeiro dígito do CEP diz a região do
// país), com preços aproximados dos Correios. Não olha o peso: é o cálculo do desenvolvimento e dos testes (sem
// MELHOR_ENVIO_TOKEN) e a reserva da produção quando o Melhor Envio não responde, para a loja não parar de vender.
// Os ids são os mesmos do Melhor Envio (1 = PAC, 2 = SEDEX).
public class FretePorTabela implements CalculadoraDeFrete {

    // preço do PAC, prazo do PAC, preço do SEDEX, prazo do SEDEX
    private record Faixa(String pac, int diasPac, String sedex, int diasSedex) {
    }

    private static final Faixa ESTADO_DE_SP = new Faixa("18.90", 5, "29.90", 2);           // CEP 0 e 1
    private static final Faixa SUDESTE_E_SUL = new Faixa("22.90", 7, "39.90", 3);          // 2 (RJ, ES), 3 (MG), 8 (PR, SC)
    private static final Faixa CENTRO_OESTE_E_RS = new Faixa("27.90", 9, "49.90", 4);      // 7 (DF, GO, TO, MT, MS, RO, AC), 9 (RS)
    private static final Faixa NORTE_E_NORDESTE = new Faixa("32.90", 12, "59.90", 5);      // 4 (BA, SE), 5 (PE, AL, PB, RN), 6 (CE, PI, MA, PA, AP, AM, RR)

    @Override
    public Cotacao calcular(String cep, List<ItemDoFrete> itens) {
        Faixa faixa = switch (cep.charAt(0)) {
            case '0', '1' -> ESTADO_DE_SP;
            case '2', '3', '8' -> SUDESTE_E_SUL;
            case '7', '9' -> CENTRO_OESTE_E_RS;
            default -> NORTE_E_NORDESTE;
        };
        return new Cotacao(List.of(
                new OpcaoDeFrete("1", "PAC", "Correios", new BigDecimal(faixa.pac()), faixa.diasPac()),
                new OpcaoDeFrete("2", "SEDEX", "Correios", new BigDecimal(faixa.sedex()), faixa.diasSedex())), false);
    }
}
