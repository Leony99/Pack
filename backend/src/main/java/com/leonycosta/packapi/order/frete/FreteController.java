package com.leonycosta.packapi.order.frete;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Frete", description = "Opções de entrega por CEP (público: a página do produto e o carrinho calculam antes do login)")
@RestController
@RequestMapping("/api/v1/frete")
@RequiredArgsConstructor
public class FreteController {

    private final FreteService freteService;

    // POST /frete { "cep": "20040020", "itens": [{ "produtoId": "...", "varianteId": "...", "quantidade": 2 }] }
    // POST, e não GET, porque as peças vão no corpo. Não muda nada no servidor.
    @Operation(summary = "Opções de entrega para o CEP, com preço e prazo (Melhor Envio; a mais barata é grátis a partir de R$ 200 em produtos)")
    @PostMapping
    public List<OpcaoDeFrete> cotar(@Valid @RequestBody CotacaoRequest request) {
        return freteService.cotar(request.cep(), request.itens());
    }
}
