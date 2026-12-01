package com.leonycosta.packapi.email;

// Quem entrega o e-mail. Na produção, o Resend (EnvioPeloResend); sem a chave dele (desenvolvimento e testes),
// só o registro no log (EnvioNoLog). A escolha fica no EmailConfig.
//
// Nunca lança exceção: um e-mail que não saiu não pode desfazer um pedido nem quebrar a requisição.
// Devolve se o envio deu certo, para quem quiser registrar.
public interface EnvioDeEmail {

    boolean enviar(Email email);
}
