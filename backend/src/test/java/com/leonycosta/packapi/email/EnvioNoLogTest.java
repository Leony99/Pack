package com.leonycosta.packapi.email;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

// Na produção sem a chave do Resend, o e-mail não é guardado nem mostrado: o link de nova senha não pode
// parar num log
class EnvioNoLogTest {

    private final Email email = new Email("ana@teste.com", "PACK — crie uma nova senha", "<p>link</p>",
            "https://loja/login/redefinir?token=segredo");

    @Test
    void desenvolvimentoGuardaOEmail() {
        EnvioNoLog envio = new EnvioNoLog(true);
        assertThat(envio.enviar(email)).isTrue();
        assertThat(envio.enviadosPara("ana@teste.com")).containsExactly(email);
    }

    @Test
    void producaoSemChaveNaoEnviaNemGuarda() {
        EnvioNoLog envio = new EnvioNoLog(false);
        assertThat(envio.enviar(email)).isFalse();
        assertThat(envio.enviadosPara("ana@teste.com")).isEmpty();
    }
}
