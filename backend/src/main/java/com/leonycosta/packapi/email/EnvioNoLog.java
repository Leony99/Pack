package com.leonycosta.packapi.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// Sem a chave do Resend: o e-mail não sai, só aparece no log.
// - Desenvolvimento e testes (mostrarConteudo = true): com o texto inteiro, inclusive o link de nova senha, para dar
//   para seguir o fluxo no computador.
// - Produção sem a chave (mostrarConteudo = false, ex.: a API publicada antes de a chave ser configurada): só o
//   assunto. O link de nova senha num log do Google Cloud deixaria quem lê os logs trocar a senha do cliente.
//
// Guarda os últimos e-mails na memória, para os testes conferirem o que foi enviado.
public class EnvioNoLog implements EnvioDeEmail {

    private static final Logger LOG = LoggerFactory.getLogger(EnvioNoLog.class);
    private static final int GUARDAR_NO_MAXIMO = 200;

    private final boolean mostrarConteudo;
    private final List<Email> enviados = new CopyOnWriteArrayList<>();

    public EnvioNoLog(boolean mostrarConteudo) {
        this.mostrarConteudo = mostrarConteudo;
    }

    @Override
    public boolean enviar(Email email) {
        if (!mostrarConteudo) {
            LOG.warn("E-mail não enviado (sem RESEND_API_KEY): \"{}\"", email.assunto());
            return false;
        }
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
