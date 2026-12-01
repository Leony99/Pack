package com.leonycosta.packapi.order.order;

import jakarta.validation.constraints.*;
import lombok.*;
import java.util.UUID;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class OrderRequest {

    @NotNull(message = "Endereço é obrigatório")
    private UUID addressId;

    // A entrega escolhida: o id da opção que POST /frete devolveu (ex.: "1" = PAC). O preço é refeito pela API, com o
    // carrinho guardado nela (nunca vem do navegador)
    @NotBlank(message = "Escolha uma opção de entrega")
    @Size(max = 20, message = "Opção de entrega inválida")
    private String frete;

    // Opcional — cliente pode finalizar sem cupom
    @Size(max = 30, message = "Código do cupom deve ter no máximo 30 caracteres")
    private String codigoCupom;
}
