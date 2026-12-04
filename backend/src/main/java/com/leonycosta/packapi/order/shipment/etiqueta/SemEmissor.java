package com.leonycosta.packapi.order.shipment.etiqueta;

import com.leonycosta.packapi.exception.BusinessException;

import java.util.List;

// Sem MELHOR_ENVIO_TOKEN: a API não compra etiquetas. A equipe compra fora e registra o envio com o rastreio.
public class SemEmissor implements EmissorDeEtiqueta {

    private static final String SEM_TOKEN = "A etiqueta pelo painel precisa do Melhor Envio ligado. "
            + "Compre a etiqueta no site do Melhor Envio e registre o envio com o rastreio";

    @Override
    public boolean ativo() {
        return false;
    }

    @Override
    public List<String> comprar(PedidoDaEtiqueta pedido) {
        throw new BusinessException(SEM_TOKEN);
    }

    @Override
    public String linkParaImprimir(List<String> ids) {
        throw new BusinessException(SEM_TOKEN);
    }

    @Override
    public List<SituacaoDaEtiqueta> situacao(List<String> ids) {
        return List.of();
    }

    @Override
    public void cancelar(List<String> ids) {
        throw new BusinessException(SEM_TOKEN);
    }
}
