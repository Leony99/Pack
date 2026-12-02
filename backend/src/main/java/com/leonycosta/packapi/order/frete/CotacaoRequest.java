package com.leonycosta.packapi.order.frete;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

// POST /frete: o CEP de destino e as peças (o produto, a variante quando houver e a quantidade).
// O preço e a embalagem vêm do banco, nunca do navegador.
public record CotacaoRequest(
        @NotBlank(message = "Informe o CEP")
        @Size(max = 9, message = "CEP inválido: informe os 8 números")
        String cep,

        @NotEmpty(message = "Informe as peças para calcular o frete")
        @Size(max = FreteService.MAXIMO_DE_ITENS, message = "No máximo 30 peças por cotação")
        List<@Valid @NotNull Item> itens) {

    public record Item(
            @NotNull(message = "Informe o produto")
            UUID produtoId,

            UUID varianteId,

            @Min(value = 1, message = "Quantidade deve ser de pelo menos 1")
            @Max(value = 99, message = "Quantidade deve ser de no máximo 99")
            int quantidade) {
    }
}
