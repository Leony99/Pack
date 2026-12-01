package com.leonycosta.packapi.email;

// Um e-mail pronto para envio: o HTML (para quem lê no app de e-mail) e o texto puro (para quem não mostra HTML,
// e para o filtro de spam, que desconfia de e-mail só com HTML)
public record Email(String para, String assunto, String html, String texto) {
}
