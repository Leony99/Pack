package com.leonycosta.packapi.order.frete;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// Com app.frete.melhor-envio.token (a variável MELHOR_ENVIO_TOKEN), o frete é cotado no Melhor Envio, com a tabela
// como reserva. Sem ele (desenvolvimento e testes), só a tabela. Como o EmailConfig: a mesma API, com ou sem a chave.
@Configuration
public class FreteConfig {

    @Bean
    CalculadoraDeFrete calculadoraDeFrete(@Value("${app.frete.melhor-envio.token:}") String token,
                                          @Value("${app.frete.melhor-envio.url}") String url,
                                          @Value("${app.frete.cep-origem}") String cepOrigem,
                                          @Value("${app.frete.melhor-envio.servicos}") String servicos,
                                          @Value("${app.frete.melhor-envio.user-agent}") String userAgent) {
        FretePorTabela tabela = new FretePorTabela();
        if (token.isBlank()) {
            LoggerFactory.getLogger(FreteConfig.class).warn("Sem MELHOR_ENVIO_TOKEN: o frete sai da tabela por região");
            return tabela;
        }
        String origem = cepOrigem.replaceAll("[^0-9]", "");
        if (origem.length() != 8) {
            throw new IllegalStateException("FRETE_CEP_ORIGEM inválido: informe os 8 números do CEP de onde a loja envia");
        }
        return new FretePeloMelhorEnvio(url, token, origem, servicos, userAgent, tabela);
    }
}
