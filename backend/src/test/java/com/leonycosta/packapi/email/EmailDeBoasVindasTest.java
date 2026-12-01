package com.leonycosta.packapi.email;

import com.leonycosta.packapi.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Quem cria a conta pelo site recebe um e-mail de boas-vindas; um cadastro recusado não manda nada
class EmailDeBoasVindasTest extends IntegrationTest {

    @Autowired
    private EnvioDeEmail envio;

    private List<Email> emails(String para) {
        return ((EnvioNoLog) envio).enviadosPara(para);
    }

    @Test
    void cadastroMandaBoasVindas() {
        Cliente c = novoCliente();

        List<Email> recebidos = emails(c.email());
        assertThat(recebidos).hasSize(1);
        Email e = recebidos.getFirst();
        assertThat(e.assunto()).isEqualTo("PACK — boas-vindas");
        assertThat(e.texto()).contains("Olá, Cliente.").contains("/conta");
    }

    @Test
    void emailRepetidoNaoMandaDeNovo() {
        Cliente c = novoCliente();
        post("/auth/register", corpo("nome", "Outra Pessoa", "email", c.email(), "telefone", "21999990000",
                "senha", "senha-" + unico()), null).esperar(409);

        assertThat(emails(c.email())).hasSize(1);
    }

    @Test
    void nomeVaiEscapadoNoHtml() {
        String email = "boas-vindas-" + unico() + "@teste.com";
        post("/auth/register", corpo("nome", "<i>Bia</i>", "email", email, "telefone", "21999990000",
                "senha", "senha-" + unico()), null).esperar(201);

        assertThat(emails(email).getFirst().html()).contains("&lt;i&gt;Bia&lt;/i&gt;").doesNotContain("<i>Bia</i>");
    }
}
