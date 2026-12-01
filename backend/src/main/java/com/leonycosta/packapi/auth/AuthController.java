package com.leonycosta.packapi.auth;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "Autenticação", description = "Cadastro e login de clientes e funcionários. O token devolvido vai no botão Authorize.")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final RecuperacaoDeSenhaService recuperacao;

    @Operation(summary = "Cadastra um cliente e já devolve o token")
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public TokenResponse register(@Valid @RequestBody RegisterRequest request, HttpServletRequest http) {
        return authService.register(request, http.getRemoteAddr());
    }

    @Operation(summary = "Login de cliente")
    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return authService.loginCustomer(request, http.getRemoteAddr());
    }

    @Operation(summary = "Login de funcionário")
    @PostMapping("/staff/login")
    public TokenResponse loginStaff(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return authService.loginStaff(request, http.getRemoteAddr());
    }

    // "Esqueci minha senha": manda o link de nova senha, se o e-mail for de um cliente. A resposta é sempre 202,
    // exista a conta ou não, para a tela não revelar quem tem cadastro
    @Operation(summary = "Envia o link de nova senha para o e-mail do cliente (resposta igual, exista a conta ou não)")
    @PostMapping("/recuperar-senha")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void recuperarSenha(@Valid @RequestBody RecuperarSenhaRequest request, HttpServletRequest http) {
        recuperacao.solicitar(request.getEmail(), http.getRemoteAddr());
    }

    @Operation(summary = "Define a nova senha com o token do link (vale 30 min e uma vez só)")
    @PostMapping("/redefinir-senha")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void redefinirSenha(@Valid @RequestBody RedefinirSenhaRequest request, HttpServletRequest http) {
        recuperacao.redefinir(request.getToken(), request.getNovaSenha(), http.getRemoteAddr());
    }

    // Troca a senha de quem está logado (cliente ou funcionário), conferindo a senha atual
    @Operation(summary = "Troca a senha do usuário logado (pede a senha atual)")
    @PatchMapping("/senha")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void trocarSenha(@Valid @RequestBody TrocaDeSenhaRequest request, JwtAuthenticationToken auth,
                            HttpServletRequest http) {
        Jwt jwt = auth.getToken();
        authService.trocarSenha(UUID.fromString(jwt.getSubject()), TipoUsuario.valueOf(jwt.getClaimAsString("tipo")),
                request, http.getRemoteAddr());
    }

    // Quem sou eu: nome, e-mail e papel atuais (do banco, e não os da hora do login: o cliente pode ter mudado
    // o nome ou o e-mail depois) e as permissões atuais do usuário logado
    @Operation(summary = "Dados do usuário dono do token")
    @GetMapping("/me")
    public UsuarioResponse me(JwtAuthenticationToken auth) {
        Jwt jwt = auth.getToken();
        List<String> permissoes = AuthorityUtils.authorityListToSet(auth.getAuthorities()).stream().sorted().toList();
        return authService.quemSou(UUID.fromString(jwt.getSubject()), TipoUsuario.valueOf(jwt.getClaimAsString("tipo")),
                permissoes);
    }
}
