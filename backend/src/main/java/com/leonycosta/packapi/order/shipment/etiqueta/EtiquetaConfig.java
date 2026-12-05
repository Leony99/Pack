package com.leonycosta.packapi.order.shipment.etiqueta;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// Com MELHOR_ENVIO_TOKEN, a equipe compra a etiqueta pelo painel, e o rastreio é acompanhado sozinho. Sem ele, a
// etiqueta é feita fora. O remetente (a loja) vem das variáveis REMETENTE_*, com o CEP de origem do frete; se faltar
// algum, a API sobe do mesmo jeito (a cotação continua), e só a compra da etiqueta é recusada, dizendo o que falta.
@Configuration
public class EtiquetaConfig {

    @Bean
    EmissorDeEtiqueta emissorDeEtiqueta(@Value("${app.frete.melhor-envio.token:}") String token,
                                        @Value("${app.frete.melhor-envio.url}") String url,
                                        @Value("${app.frete.melhor-envio.user-agent}") String userAgent,
                                        @Value("${app.frete.melhor-envio.servicos}") String servicos,
                                        @Value("${app.frete.cep-origem}") String cep,
                                        @Value("${app.etiqueta.remetente.nome:}") String nome,
                                        @Value("${app.etiqueta.remetente.documento:}") String documento,
                                        @Value("${app.etiqueta.remetente.telefone:}") String telefone,
                                        @Value("${app.etiqueta.remetente.email:}") String email,
                                        @Value("${app.etiqueta.remetente.rua:}") String rua,
                                        @Value("${app.etiqueta.remetente.numero:}") String numero,
                                        @Value("${app.etiqueta.remetente.complemento:}") String complemento,
                                        @Value("${app.etiqueta.remetente.bairro:}") String bairro,
                                        @Value("${app.etiqueta.remetente.cidade:}") String cidade,
                                        @Value("${app.etiqueta.remetente.uf:}") String uf) {
        if (token.isBlank()) {
            return new SemEmissor();
        }
        PedidoDaEtiqueta.Pessoa remetente = new PedidoDaEtiqueta.Pessoa(nome, documento.replaceAll("[^0-9]", ""),
                telefone, email.isBlank() ? null : email, cep.replaceAll("[^0-9]", ""), rua, numero, complemento,
                bairro, cidade, uf.toUpperCase());
        return new EtiquetaPeloMelhorEnvio(url, token, userAgent, remetente, servicos);
    }
}
