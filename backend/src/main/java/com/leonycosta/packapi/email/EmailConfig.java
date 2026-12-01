package com.leonycosta.packapi.email;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

// Com app.email.resend-chave (a variável RESEND_API_KEY, na produção), os e-mails saem pelo Resend.
// Sem ela, ficam só no log: com o conteúdo no desenvolvimento e nos testes, e só o assunto no perfil prod
// (o link de nova senha não pode ir para os logs da produção).
@Configuration
public class EmailConfig {

    @Bean
    EnvioDeEmail envioDeEmail(@Value("${app.email.resend-chave:}") String chave,
                              @Value("${app.email.remetente}") String remetente, Environment ambiente) {
        if (chave.isBlank()) {
            boolean producao = ambiente.matchesProfiles("prod");
            LoggerFactory.getLogger(EmailConfig.class).warn(producao
                    ? "Sem RESEND_API_KEY na produção: os e-mails NÃO são enviados"
                    : "Sem RESEND_API_KEY: os e-mails ficam só no log");
            return new EnvioNoLog(!producao);
        }
        return new EnvioPeloResend(chave, remetente);
    }
}
