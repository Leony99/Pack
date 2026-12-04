package com.leonycosta.packapi.order.payment.gateway;

import org.junit.jupiter.api.Test;

import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

// A assinatura do aviso do Mercado Pago: HMAC-SHA256 de "id:<data.id>;request-id:<x-request-id>;ts:<ts>;" com a chave
// secreta do webhook. Só passa o aviso assinado com a mesma chave e com os mesmos id, request-id e hora.
class AssinaturaDoMercadoPagoTest {

    private final AssinaturaDoMercadoPago assinatura = new AssinaturaDoMercadoPago("segredo-do-webhook");

    private String cabecalho(AssinaturaDoMercadoPago quem, String id, String requestId, String ts) {
        byte[] hmac = quem.hmac("id:" + id + ";request-id:" + requestId + ";ts:" + ts + ";");
        return "ts=" + ts + ",v1=" + HexFormat.of().formatHex(hmac);
    }

    @Test
    void avisoAssinadoComAMesmaChavePassa() {
        assertThat(assinatura.valida("123", "req-1", cabecalho(assinatura, "123", "req-1", "1704908010"))).isTrue();
    }

    @Test
    void aceitaEspacosEntreAsPartesDoCabecalho() {
        String c = cabecalho(assinatura, "123", "req-1", "1704908010").replace(",", ", ");
        assertThat(assinatura.valida("123", "req-1", c)).isTrue();
    }

    @Test
    void outraChaveNaoPassa() {
        AssinaturaDoMercadoPago outra = new AssinaturaDoMercadoPago("outra-chave");
        assertThat(assinatura.valida("123", "req-1", cabecalho(outra, "123", "req-1", "1704908010"))).isFalse();
    }

    @Test
    void assinaturaDeOutroPagamentoNaoPassa() {
        // a assinatura de um aviso não serve para outro pagamento, nem para outro request-id
        String c = cabecalho(assinatura, "123", "req-1", "1704908010");
        assertThat(assinatura.valida("999", "req-1", c)).isFalse();
        assertThat(assinatura.valida("123", "req-2", c)).isFalse();
    }

    @Test
    void cabecalhoIncompletoOuEstranhoNaoPassa() {
        assertThat(assinatura.valida("123", "req-1", null)).isFalse();
        assertThat(assinatura.valida("123", null, "ts=1,v1=00")).isFalse();
        assertThat(assinatura.valida("123", "req-1", "ts=1704908010")).isFalse();
        assertThat(assinatura.valida("123", "req-1", "ts=1704908010,v1=nao-e-hexadecimal")).isFalse();
    }

    @Test
    void semSegredoConfiguradoNadaPassa() {
        AssinaturaDoMercadoPago semSegredo = new AssinaturaDoMercadoPago("");
        assertThat(semSegredo.valida("123", "req-1", cabecalho(assinatura, "123", "req-1", "1704908010"))).isFalse();
    }
}
