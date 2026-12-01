package com.leonycosta.packapi.email;

import com.leonycosta.packapi.auth.ContaCriada;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

// Boas-vindas a quem cria a conta pelo site. AFTER_COMMIT, como os avisos do pedido: só sai se o cadastro gravou,
// e uma falha no envio não desfaz o cadastro (o EnvioDeEmail nunca lança).
@Component
@RequiredArgsConstructor
public class EmailDeBoasVindas {

    private final EnvioDeEmail envio;
    private final ModelosDeEmail modelos;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void aoCriarConta(ContaCriada conta) {
        envio.enviar(modelos.boasVindas(conta.email(), conta.nome()));
    }
}
