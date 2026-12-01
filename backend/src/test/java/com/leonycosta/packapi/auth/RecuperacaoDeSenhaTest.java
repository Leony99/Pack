package com.leonycosta.packapi.auth;

import com.leonycosta.packapi.email.Email;
import com.leonycosta.packapi.email.EnvioDeEmail;
import com.leonycosta.packapi.email.EnvioNoLog;
import com.leonycosta.packapi.support.IntegrationTest;
import com.leonycosta.packapi.support.Resposta;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

// "Esqueci minha senha": o link chega por e-mail (nos testes, o EnvioNoLog guarda os e-mails), vale uma vez só,
// por 30 minutos, e a resposta do pedido não revela se o e-mail tem conta
class RecuperacaoDeSenhaTest extends IntegrationTest {

    private static final Pattern TOKEN = Pattern.compile("token=([A-Za-z0-9_-]+)");

    @Autowired
    private EnvioDeEmail envio;

    @Autowired
    private TokenDeRecuperacaoRepository tokens;

    // Só os e-mails de nova senha (o cadastro também manda o de boas-vindas)
    private List<Email> emails(String para) {
        return ((EnvioNoLog) envio).enviadosPara(para).stream()
                .filter(e -> e.assunto().contains("nova senha")).toList();
    }

    private String pedirLink(String email) {
        post("/auth/recuperar-senha", corpo("email", email), null).esperar(202);
        List<Email> recebidos = emails(email.toLowerCase());
        Matcher m = TOKEN.matcher(recebidos.getLast().texto());
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    @Test
    void linkPorEmailTrocaASenha() {
        Cliente c = novoCliente();

        String token = pedirLink(c.email());
        Email email = emails(c.email()).getLast();
        assertThat(email.assunto()).contains("nova senha");
        assertThat(email.html()).contains("/login/redefinir?token=" + token);

        post("/auth/redefinir-senha", corpo("token", token, "novaSenha", "senha-nova-123"), null).esperar(204);

        post("/auth/login", corpo("email", c.email(), "senha", c.senha()), null).esperar(401);
        post("/auth/login", corpo("email", c.email(), "senha", "senha-nova-123"), null).esperar(200);
    }

    @Test
    void emailSemContaTemAMesmaRespostaENaoEnviaNada() {
        String email = "ninguem-" + unico() + "@teste.com";
        post("/auth/recuperar-senha", corpo("email", email), null).esperar(202);
        assertThat(emails(email)).isEmpty();
    }

    @Test
    void emailComMaiusculasAchaAConta() {
        Cliente c = novoCliente();
        String token = pedirLink(c.email().toUpperCase());
        post("/auth/redefinir-senha", corpo("token", token, "novaSenha", "senha-nova-123"), null).esperar(204);
    }

    @Test
    void linkValeUmaVezSo() {
        Cliente c = novoCliente();
        String token = pedirLink(c.email());
        post("/auth/redefinir-senha", corpo("token", token, "novaSenha", "senha-nova-123"), null).esperar(204);

        Resposta r = post("/auth/redefinir-senha", corpo("token", token, "novaSenha", "outra-senha-456"), null);
        r.esperar(422);
        assertThat(r.str("$.message")).contains("inválido");
        post("/auth/login", corpo("email", c.email(), "senha", "senha-nova-123"), null).esperar(200);
    }

    @Test
    void linkNovoInvalidaOAnterior() {
        Cliente c = novoCliente();
        String antigo = pedirLink(c.email());
        String novo = pedirLink(c.email());

        post("/auth/redefinir-senha", corpo("token", antigo, "novaSenha", "senha-nova-123"), null).esperar(422);
        post("/auth/redefinir-senha", corpo("token", novo, "novaSenha", "senha-nova-123"), null).esperar(204);
    }

    @Test
    void linkVencidoNaoTrocaASenha() {
        Cliente c = novoCliente();
        String token = pedirLink(c.email());
        TokenDeRecuperacao registro = tokens.findByTokenHash(RecuperacaoDeSenhaService.hash(token)).orElseThrow();
        registro.setExpiraEm(LocalDateTime.now().minusMinutes(1));
        tokens.save(registro);

        post("/auth/redefinir-senha", corpo("token", token, "novaSenha", "senha-nova-123"), null).esperar(422);
        post("/auth/login", corpo("email", c.email(), "senha", c.senha()), null).esperar(200);
    }

    @Test
    void bancoGuardaSoOHashDoToken() {
        Cliente c = novoCliente();
        String token = pedirLink(c.email());
        assertThat(tokens.findAll()).noneMatch(t -> t.getTokenHash().equals(token));
        assertThat(tokens.findByTokenHash(RecuperacaoDeSenhaService.hash(token))).isPresent();
    }

    @Test
    void tokenInventadoDa422() {
        post("/auth/redefinir-senha", corpo("token", "token-inventado", "novaSenha", "senha-nova-123"), null)
                .esperar(422);
    }

    @Test
    void novaSenhaSegueAsRegrasDoCadastro() {
        Cliente c = novoCliente();
        String token = pedirLink(c.email());
        post("/auth/redefinir-senha", corpo("token", token, "novaSenha", "curta"), null).esperar(400);
        post("/auth/redefinir-senha", corpo("token", token, "novaSenha", "x".repeat(33)), null).esperar(400);
    }

    @Test
    void cadaEmailRecebeNoMaximoTresLinks() {
        Cliente c = novoCliente();
        for (int i = 0; i < 3; i++) {
            post("/auth/recuperar-senha", corpo("email", c.email()), null).esperar(202);
        }
        Resposta bloqueado = post("/auth/recuperar-senha", corpo("email", c.email()), null);
        bloqueado.esperar(429);
        assertThat(emails(c.email())).hasSize(3);
    }

    @Test
    void emailInvalidoDa400() {
        post("/auth/recuperar-senha", corpo("email", "nao-e-email"), null).esperar(400);
    }

    @Test
    void nomeDoClienteVaiEscapadoNoHtml() {
        String email = "html-" + unico() + "@teste.com";
        post("/auth/register", corpo("nome", "<b>Ana</b>", "email", email, "telefone", "21999990000",
                "senha", "senha-" + unico()), null).esperar(201);
        pedirLink(email);
        String html = emails(email).getLast().html();
        assertThat(html).contains("&lt;b&gt;Ana&lt;/b&gt;").doesNotContain("<b>Ana</b>");
    }
}
