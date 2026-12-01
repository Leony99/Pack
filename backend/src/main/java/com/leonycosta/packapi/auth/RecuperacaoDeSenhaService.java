package com.leonycosta.packapi.auth;

import com.leonycosta.packapi.customer.customer.Customer;
import com.leonycosta.packapi.customer.customer.CustomerRepository;
import com.leonycosta.packapi.email.EnvioDeEmail;
import com.leonycosta.packapi.email.ModelosDeEmail;
import com.leonycosta.packapi.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

// "Esqueci minha senha" do cliente, em dois passos:
//
// 1. solicitar(email): se o e-mail é de um cliente, gera um token aleatório de 256 bits, guarda só o hash SHA-256
//    dele (com validade de 30 min) e manda por e-mail o link do site com o token. Apaga os links anteriores.
//    A resposta é sempre a mesma, exista o e-mail ou não: assim a tela não serve para descobrir quem tem conta.
// 2. redefinir(token, novaSenha): confere o hash, a validade e se o link já foi usado; troca a senha (BCrypt),
//    marca o link como usado e apaga os outros links do cliente.
//
// Só para clientes: a senha de um funcionário é trocada pelo admin no painel.
@Service
public class RecuperacaoDeSenhaService {

    private static final SecureRandom ALEATORIO = new SecureRandom();
    private static final String LINK_INVALIDO = "Este link de nova senha é inválido, já foi usado ou venceu. Peça um novo.";

    private final CustomerRepository customers;
    private final TokenDeRecuperacaoRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final LimiteDeTentativas limite;
    private final EnvioDeEmail envio;
    private final ModelosDeEmail modelos;
    private final long validadeMinutos;

    public RecuperacaoDeSenhaService(CustomerRepository customers, TokenDeRecuperacaoRepository tokens,
                                     PasswordEncoder passwordEncoder, LimiteDeTentativas limite, EnvioDeEmail envio,
                                     ModelosDeEmail modelos,
                                     @Value("${app.recuperacao.validade-minutos}") long validadeMinutos) {
        this.customers = customers;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.limite = limite;
        this.envio = envio;
        this.modelos = modelos;
        this.validadeMinutos = validadeMinutos;
    }

    @Transactional
    public void solicitar(String emailInformado, String ip) {
        String email = emailInformado.trim().toLowerCase();
        limite.verificarERecuperar(ip, email);
        Optional<Customer> cliente = customers.findByEmail(email);
        if (cliente.isEmpty()) return; // mesma resposta: não revela que o e-mail não tem conta

        Customer c = cliente.get();
        tokens.apagarDoCliente(c.getId());
        String token = novoToken();
        TokenDeRecuperacao registro = new TokenDeRecuperacao();
        registro.setCustomer(c);
        registro.setTokenHash(hash(token));
        registro.setCriadoEm(LocalDateTime.now());
        registro.setExpiraEm(LocalDateTime.now().plusMinutes(validadeMinutos));
        tokens.save(registro);

        envio.enviar(modelos.recuperacaoDeSenha(c.getEmail(), c.getNome(), token, validadeMinutos));
    }

    @Transactional
    public void redefinir(String token, String novaSenha, String ip) {
        limite.verificarIp(ip);
        TokenDeRecuperacao registro = tokens.findByTokenHash(hash(token))
                .filter(t -> t.getUsadoEm() == null && LocalDateTime.now().isBefore(t.getExpiraEm()))
                .orElse(null);
        if (registro == null) {
            limite.linkInvalido(ip);
            throw new BusinessException(LINK_INVALIDO);
        }
        Customer c = registro.getCustomer();
        c.setSenhaHash(passwordEncoder.encode(novaSenha));
        // o link vale uma vez só: marca este e apaga os outros links do cliente
        registro.setUsadoEm(LocalDateTime.now());
        tokens.apagarOutrosDoCliente(c.getId(), registro.getId());
    }

    // 32 bytes aleatórios em base64 de URL (43 caracteres, sem "+", "/" nem "="): cabe no link sem codificar
    private static String novoToken() {
        byte[] bytes = new byte[32];
        ALEATORIO.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    // SHA-256 basta (e não o BCrypt): o token tem 256 bits aleatórios, impossível de adivinhar, e o hash
    // precisa ser o mesmo a cada cálculo para ser procurado no banco
    static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
