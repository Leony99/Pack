package com.leonycosta.packapi.order.frete;

import java.util.List;

// Quem calcula o preço e o prazo da entrega. Duas implementações (ver FreteConfig):
// - FretePeloMelhorEnvio: o preço real, com MELHOR_ENVIO_TOKEN (produção);
// - FretePorTabela: uma tabela por região do CEP, sem token (desenvolvimento e testes) e como reserva quando o
//   Melhor Envio não responde.
// cep: só os 8 números. As opções voltam sem o frete grátis (quem aplica é o FreteService).
public interface CalculadoraDeFrete {

    List<OpcaoDeFrete> calcular(String cep, List<ItemDoFrete> itens);
}
