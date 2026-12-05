package com.leonycosta.packapi.order.shipment.etiqueta;

import com.leonycosta.packapi.order.frete.ItemDoFrete;

import java.util.List;
import java.util.UUID;

// O que a etiqueta precisa do pedido: o serviço escolhido no checkout, quem recebe e as peças, com a embalagem de
// cada produto (as mesmas medidas da cotação) e o nome, que vai na declaração de conteúdo.
// servicoId: o id do serviço no Melhor Envio; nos pedidos de antes dele, vazio, e o serviço é achado pelo nome.
public record PedidoDaEtiqueta(UUID pedidoId, String servicoId, String servicoNome, String transportadora,
                               Pessoa destinatario, List<Peca> pecas) {

    // Remetente (a loja) ou destinatário. documento: CPF (11 números) ou CNPJ (14)
    public record Pessoa(String nome, String documento, String telefone, String email, String cep, String rua,
                         String numero, String complemento, String bairro, String cidade, String uf) {
    }

    // id: o do item do pedido (o Melhor Envio devolve em qual pacote cada peça foi)
    public record Peca(String id, String nome, ItemDoFrete item) {
    }
}
