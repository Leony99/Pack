package com.leonycosta.packapi.email;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// Com app.email.resend-chave (a variável RESEND_API_KEY, na produção), os e-mails saem pelo Resend.
// Sem ela, ficam só no log (desenvolvimento e testes).
@Configuration
public class EmailConfig {

    @Bean
    EnvioDeEmail envioDeEmail(@Value("${app.email.resend-chave:}") String chave,
                              @Value("${app.email.remetente}") String remetente) {
        if (chave.isBlank()) {
            LoggerFactory.getLogger(EmailConfig.class).info("Sem RESEND_API_KEY: os e-mails ficam só no log");
            return new EnvioNoLog();
        }
        return new EnvioPeloResend(chave, remetente);
    }
}
