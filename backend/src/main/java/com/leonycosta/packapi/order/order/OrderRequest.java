package com.leonycosta.packapi.order.order;

import jakarta.validation.constraints.*;
import lombok.*;
import java.math.BigDecimal;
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

    // Opcional: o preço do frete que o cliente viu (o site sempre manda). Não define o preço, só confere: se o refeito
    // pela API for outro, o pedido é recusado com o preço novo
    @DecimalMin(value = "0.00", message = "Valor do frete inválido")
    @Digits(integer = 6, fraction = 2, message = "Valor do frete inválido")
    private BigDecimal freteValor;

    // O CPF de quem recebe (a etiqueta do envio exige). Opcional quando a conta já tem um: o informado aqui é
    // guardado na conta, para vir preenchido na próxima compra
    @Size(max = 14, message = "CPF inválido")
    private String cpf;

    // Opcional — cliente pode finalizar sem cupom
    @Size(max = 30, message = "Código do cupom deve ter no máximo 30 caracteres")
    private String codigoCupom;
}
