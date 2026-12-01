package com.leonycosta.packapi.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

// Envio pela API REST do Resend (https://resend.com), sem biblioteca própria: um POST com a chave no cabeçalho.
//
// Sem domínio próprio verificado no Resend, o remetente é o de testes dele (onboarding@resend.dev) e ele só entrega
// para o e-mail da conta: para os outros endereços, responde 403 e o envio fica só no log. Com um domínio,
// basta trocar o remetente (EMAIL_REMETENTE), sem mudar código.
//
// O envio é síncrono, dentro da requisição: no Cloud Run, a CPU só fica ligada enquanto uma requisição está aberta,
// e um envio em segundo plano, depois da resposta, poderia nunca terminar. Por isso o tempo é curto (5 s).
public class EnvioPeloResend implements EnvioDeEmail {

    private static final Logger LOG = LoggerFactory.getLogger(EnvioPeloResend.class);
    private static final String URL = "https://api.resend.com/emails";

    private final String chave;
    private final String remetente;
    private final RestClient http;

    public EnvioPeloResend(String chave, String remetente) {
        this.chave = chave;
        this.remetente = remetente;
        SimpleClientHttpRequestFactory tempos = new SimpleClientHttpRequestFactory();
        tempos.setConnectTimeout(Duration.ofSeconds(5));
        tempos.setReadTimeout(Duration.ofSeconds(5));
        this.http = RestClient.builder().requestFactory(tempos).build();
    }

    @Override
    public boolean enviar(Email email) {
        try {
            http.post()
                    .uri(URL)
                    .header("Authorization", "Bearer " + chave)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "from", remetente,
                            "to", email.para(),
                            "subject", email.assunto(),
                            "html", email.html(),
                            "text", email.texto()))
                    .retrieve()
                    .toBodilessEntity();
            LOG.info("E-mail enviado: \"{}\"", email.assunto());
            return true;
        } catch (Exception e) {
            // sem o endereço do cliente no log: só o assunto e o motivo
            LOG.warn("E-mail não enviado (\"{}\"): {}", email.assunto(), e.getMessage());
            return false;
        }
    }
}
