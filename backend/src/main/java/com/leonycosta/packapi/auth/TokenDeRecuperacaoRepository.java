package com.leonycosta.packapi.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface TokenDeRecuperacaoRepository extends JpaRepository<TokenDeRecuperacao, UUID> {

    Optional<TokenDeRecuperacao> findByTokenHash(String tokenHash);

    // Um link novo (ou a senha trocada) invalida os anteriores do mesmo cliente
    @Modifying
    @Query("delete from TokenDeRecuperacao t where t.customer.id = :customerId")
    void apagarDoCliente(UUID customerId);

    // Depois de usar um link: os outros do mesmo cliente deixam de valer (o usado fica, marcado com usadoEm)
    @Modifying
    @Query("delete from TokenDeRecuperacao t where t.customer.id = :customerId and t.id <> :manter")
    void apagarOutrosDoCliente(UUID customerId, UUID manter);
}
