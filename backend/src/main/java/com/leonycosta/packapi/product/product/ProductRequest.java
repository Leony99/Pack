package com.leonycosta.packapi.product.product;

import jakarta.validation.constraints.*;
import lombok.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class ProductRequest {

    @NotBlank(message = "Nome é obrigatório")
    @Size(max = 100, message = "Nome deve ter no máximo 100 caracteres")
    private String nome;

    @Size(max = 2000, message = "Descrição deve ter no máximo 2000 caracteres")
    private String descricao;

    @NotNull(message = "Preço é obrigatório")
    @DecimalMin(value = "0.01", message = "Preço deve ser maior que zero")
    @DecimalMax(value = "1000000.00", message = "Preço deve ser no máximo 1.000.000,00")
    @Digits(integer = 7, fraction = 2, message = "Preço deve ter no máximo 2 casas decimais")
    private BigDecimal preco;

    // Opcional — se não enviado o Service gera automaticamente a partir do nome
    @Size(max = 120, message = "Slug deve ter no máximo 120 caracteres")
    private String slug;

    // A embalagem de envio, para o cálculo do frete. Ao criar, os quatro são obrigatórios; ao editar, null mantém
    // o valor atual. Limites dos Correios e das transportadoras do Melhor Envio: até 30 kg e 100 cm por lado
    @Min(value = 1, message = "Peso deve ser de pelo menos 1 g")
    @Max(value = 30000, message = "Peso deve ser de no máximo 30.000 g (30 kg)")
    private Integer pesoGramas;

    @Min(value = 1, message = "Altura deve ser de pelo menos 1 cm")
    @Max(value = 100, message = "Altura deve ser de no máximo 100 cm")
    private Integer alturaCm;

    @Min(value = 1, message = "Largura deve ser de pelo menos 1 cm")
    @Max(value = 100, message = "Largura deve ser de no máximo 100 cm")
    private Integer larguraCm;

    @Min(value = 1, message = "Comprimento deve ser de pelo menos 1 cm")
    @Max(value = 100, message = "Comprimento deve ser de no máximo 100 cm")
    private Integer comprimentoCm;

    // As tags do produto. Ao criar, é obrigatório: pelo menos uma tag de ESTILO e exatamente uma de
    // CATEGORIA (COLECAO e as sem filtro são opcionais). Ao editar, null mantém as tags como estão
    @Size(max = 30, message = "No máximo 30 tags por produto")
    private List<UUID> tagIds;
}
