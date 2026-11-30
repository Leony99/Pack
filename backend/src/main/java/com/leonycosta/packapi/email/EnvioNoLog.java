package com.leonycosta.packapi.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// Sem a chave do Resend (desenvolvimento e testes): o e-mail não sai, só aparece no log, com o texto inteiro
// (inclusive o link de nova senha), para dar para seguir o fluxo no computador.
// Nunca é usado na produção: lá a chave existe, e o link de nova senha não pode aparecer em log.
//
// Guarda os últimos e-mails na memória, para os testes conferirem o que foi enviado.
public class EnvioNoLog implements EnvioDeEmail {

    private static final Logger LOG = LoggerFactory.getLogger(EnvioNoLog.class);
    private static final int GUARDAR_NO_MAXIMO = 200;

    private final List<Email> enviados = new CopyOnWriteArrayList<>();

    @Override
    public boolean enviar(Email email) {
        LOG.info("E-mail (só no log, sem RESEND_API_KEY) para {}: {}\n{}", email.para(), email.assunto(), email.texto());
        enviados.add(email);
        if (enviados.size() > GUARDAR_NO_MAXIMO) {
            enviados.removeFirst();
        }
        return true;
    }

    // Os e-mails enviados para um endereço, do mais antigo ao mais novo (usado nos testes)
    public List<Email> enviadosPara(String para) {
        return enviados.stream().filter(e -> e.para().equalsIgnoreCase(para)).toList();
    }
}
