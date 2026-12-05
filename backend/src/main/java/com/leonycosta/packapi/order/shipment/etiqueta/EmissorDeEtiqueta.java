package com.leonycosta.packapi.order.shipment.etiqueta;

import java.util.List;

// Quem compra e acompanha as etiquetas do envio. Duas implementações (ver EtiquetaConfig):
// - EtiquetaPeloMelhorEnvio: com MELHOR_ENVIO_TOKEN, compra a etiqueta com o saldo da carteira do Melhor Envio;
// - SemEmissor: sem token, a etiqueta é feita fora da API (a equipe registra o envio e o rastreio à mão).
public interface EmissorDeEtiqueta {

    boolean ativo();

    // Compra e gera as etiquetas do pedido (uma por pacote). Devolve os ids delas no Melhor Envio. Recusa com
    // BusinessException quando o Melhor Envio não aceita (sem saldo, dados que faltam, serviço indisponível)
    List<String> comprar(PedidoDaEtiqueta pedido);

    // O link do PDF das etiquetas, para imprimir (abre sem login)
    String linkParaImprimir(List<String> ids);

    // A situação de cada etiqueta (postada, entregue...) e o código de rastreio
    List<SituacaoDaEtiqueta> situacao(List<String> ids);

    // Cancela as etiquetas ainda não postadas; o valor volta para a carteira
    void cancelar(List<String> ids);
}
