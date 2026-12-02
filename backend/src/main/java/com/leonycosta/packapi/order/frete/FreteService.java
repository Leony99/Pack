package com.leonycosta.packapi.order.frete;

import com.leonycosta.packapi.exception.BusinessException;
import com.leonycosta.packapi.exception.ParametroInvalidoException;
import com.leonycosta.packapi.product.product.Product;
import com.leonycosta.packapi.product.product.ProductRepository;
import com.leonycosta.packapi.product.product_variant.ProductVariant;
import com.leonycosta.packapi.product.product_variant.ProductVariantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

// O frete da loja: monta o pacote com a embalagem de cada produto, pede a cotação à CalculadoraDeFrete (Melhor
// Envio ou tabela) e aplica a regra da loja: a opção mais barata sai grátis quando os produtos somam pelo menos
// FRETE_GRATIS_A_PARTIR (antes do cupom). As outras são sempre cobradas.
//
// A mesma conta vale para a página do produto, o carrinho e o checkout. No checkout, o preço é refeito aqui, com o
// carrinho guardado na API: o navegador só diz qual opção escolheu (o id), nunca o preço.
//
// Cotações recentes ficam guardadas por 10 minutos (mesmo CEP e mesmas peças): o cliente que calcula no carrinho e
// fecha o pedido em seguida paga o preço que viu, e a rota pública não vira um jeito de gastar a cota do Melhor Envio.
// As da tabela de reserva (Melhor Envio fora do ar) não ficam guardadas, para a loja voltar ao preço real logo.
//
// O checkout pode mandar também o preço que o cliente viu (freteValor): se o refeito for outro (a cotação venceu e o
// preço mudou, ou o Melhor Envio voltou depois da reserva), o pedido é recusado com o preço novo, e o cliente confere.
@Service
@RequiredArgsConstructor
public class FreteService {

    public static final BigDecimal FRETE_GRATIS_A_PARTIR = new BigDecimal("200");
    public static final int MAXIMO_DE_ITENS = 30;
    private static final Duration GUARDAR_POR = Duration.ofMinutes(10);
    private static final int GUARDAR_NO_MAXIMO = 2000;

    private final CalculadoraDeFrete calculadora;
    private final ProductRepository produtos;
    private final ProductVariantRepository variantes;

    private record Guardada(List<OpcaoDeFrete> opcoes, Instant vence) {
    }

    private final Map<String, Guardada> guardadas = new ConcurrentHashMap<>();

    // Cotação pública (página do produto, carrinho): as peças pelo id do produto e, quando houver, da variante
    // (que pode ter preço próprio)
    @Transactional(readOnly = true)
    public List<OpcaoDeFrete> cotar(String cep, List<CotacaoRequest.Item> pedidos) {
        if (pedidos == null || pedidos.isEmpty()) {
            throw new ParametroInvalidoException("Informe as peças para calcular o frete");
        }
        if (pedidos.size() > MAXIMO_DE_ITENS) {
            throw new ParametroInvalidoException("No máximo " + MAXIMO_DE_ITENS + " peças por cotação");
        }
        Map<UUID, Product> porId = produtos.findAllById(pedidos.stream().map(CotacaoRequest.Item::produtoId).toList())
                .stream().collect(Collectors.toMap(Product::getId, p -> p));
        List<ItemDoFrete> itens = new ArrayList<>();
        for (CotacaoRequest.Item pedido : pedidos) {
            Product produto = porId.get(pedido.produtoId());
            if (produto == null) {
                throw new ParametroInvalidoException("Produto não encontrado: " + pedido.produtoId());
            }
            BigDecimal preco = produto.getPreco();
            if (pedido.varianteId() != null) {
                ProductVariant variante = variantes.findById(pedido.varianteId())
                        .filter(v -> v.getProduct().getId().equals(produto.getId()))
                        .orElseThrow(() -> new ParametroInvalidoException("Variante não encontrada: " + pedido.varianteId()));
                if (variante.getPreco() != null) preco = variante.getPreco();
            }
            itens.add(item(produto, preco, pedido.quantidade()));
        }
        return cotarItens(cep, itens);
    }

    // As peças já montadas (o checkout monta a partir do carrinho)
    public List<OpcaoDeFrete> cotarItens(String cep, List<ItemDoFrete> itens) {
        String numeros = cepValido(cep);
        List<OpcaoDeFrete> opcoes = guardadaOuNova(numeros, itens);
        if (opcoes.isEmpty()) {
            throw new BusinessException("Nenhuma transportadora entrega neste CEP. Confira o CEP digitado");
        }
        BigDecimal subtotal = itens.stream()
                .map(i -> i.valorUnitario().multiply(BigDecimal.valueOf(i.quantidade())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (subtotal.compareTo(FRETE_GRATIS_A_PARTIR) < 0) {
            return opcoes;
        }
        OpcaoDeFrete maisBarata = opcoes.stream().min(Comparator.comparing(OpcaoDeFrete::preco)).orElseThrow();
        return opcoes.stream()
                .map(o -> o == maisBarata ? o.comPreco(BigDecimal.ZERO.setScale(2)) : o)
                .toList();
    }

    // A opção escolhida no checkout, pelo id, com o preço refeito. precoVisto (opcional): o preço que o cliente viu;
    // se o refeito for outro, recusa com o preço novo, para ninguém pagar um frete que não viu
    public OpcaoDeFrete opcao(String cep, List<ItemDoFrete> itens, String id, BigDecimal precoVisto) {
        OpcaoDeFrete opcao = cotarItens(cep, itens).stream()
                .filter(o -> o.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "Essa opção de entrega não está disponível para este endereço. Calcule o frete de novo"));
        if (precoVisto != null && opcao.preco().compareTo(precoVisto) != 0) {
            throw new BusinessException("O frete mudou para " + reais(opcao.preco()) + ". Confira e conclua de novo");
        }
        return opcao;
    }

    private static String reais(BigDecimal valor) {
        return "R$ " + valor.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    public static ItemDoFrete item(Product produto, BigDecimal preco, int quantidade) {
        return new ItemDoFrete(produto.getId(), produto.getPesoGramas(), produto.getAlturaCm(), produto.getLarguraCm(),
                produto.getComprimentoCm(), preco, quantidade);
    }

    private List<OpcaoDeFrete> guardadaOuNova(String cep, List<ItemDoFrete> itens) {
        String chave = cep + "|" + itens.stream()
                .map(i -> i.produtoId() + ":" + i.quantidade() + ":" + i.valorUnitario().stripTrailingZeros().toPlainString()
                        + ":" + i.pesoGramas() + "x" + i.alturaCm() + "x" + i.larguraCm() + "x" + i.comprimentoCm())
                .sorted()
                .collect(Collectors.joining(","));
        Instant agora = Instant.now();
        Guardada guardada = guardadas.get(chave);
        if (guardada != null && guardada.vence().isAfter(agora)) {
            return guardada.opcoes();
        }
        Cotacao cotacao = calculadora.calcular(cep, itens);
        List<OpcaoDeFrete> opcoes = cotacao.opcoes();
        if (guardadas.size() >= GUARDAR_NO_MAXIMO) {
            guardadas.values().removeIf(g -> !g.vence().isAfter(agora));
            if (guardadas.size() >= GUARDAR_NO_MAXIMO) guardadas.clear();
        }
        // a da reserva não é guardada: o próximo cálculo tenta o Melhor Envio de novo
        if (!opcoes.isEmpty() && !cotacao.daReserva()) {
            guardadas.put(chave, new Guardada(opcoes, agora.plus(GUARDAR_POR)));
        }
        return opcoes;
    }

    private static String cepValido(String cep) {
        String numeros = cep == null ? "" : cep.replaceAll("[^0-9]", "");
        if (numeros.length() != 8) {
            throw new ParametroInvalidoException("CEP inválido: informe os 8 números");
        }
        return numeros;
    }
}
