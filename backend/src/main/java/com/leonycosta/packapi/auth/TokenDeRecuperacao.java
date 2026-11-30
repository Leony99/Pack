package com.leonycosta.packapi.auth;

import com.leonycosta.packapi.customer.customer.Customer;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

// Um link de nova senha. Guarda só o hash do token (o token em si vai no e-mail e não fica em lugar nenhum).
// Vale até expiraEm e uma vez só (usadoEm preenchido = já usado).
@Entity
@Table(name = "password_reset_tokens")
@Getter @Setter @NoArgsConstructor
public class TokenDeRecuperacao {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "expira_em", nullable = false)
    private LocalDateTime expiraEm;

    @Column(name = "usado_em")
    private LocalDateTime usadoEm;

    @Column(name = "criado_em", nullable = false)
    private LocalDateTime criadoEm;
}
