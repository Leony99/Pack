package com.leonycosta.packapi.auth;

// Publicado pelo AuthService quando o cliente cria a conta pelo site. O e-mail de boas-vindas sai depois do commit
// (EmailDeBoasVindas): um cadastro que falha não manda e-mail.
public record ContaCriada(String nome, String email) {
}
