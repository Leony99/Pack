package com.leonycosta.packapi.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// POST /auth/redefinir-senha: o token do link e a nova senha, com as mesmas regras do cadastro
@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class RedefinirSenhaRequest {

    @NotBlank(message = "Link inválido")
    @Size(max = 100, message = "Link inválido")
    private String token;

    @NotBlank(message = "Nova senha é obrigatória")
    @Size(min = 8, max = 32, message = "Senha deve ter entre 8 e 32 caracteres")
    @CabeNoBcrypt
    private String novaSenha;
}
