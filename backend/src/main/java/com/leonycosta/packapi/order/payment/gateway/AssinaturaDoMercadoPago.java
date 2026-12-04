package com.leonycosta.packapi.order.payment.gateway;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

// Confere se um aviso (webhook) veio mesmo do Mercado Pago. Ele assina cada aviso com a chave secreta que o painel
// mostra em "Suas integrações > Webhooks" (MERCADO_PAGO_WEBHOOK_SEGREDO):
//   x-signature: ts=<hora>,v1=<HMAC-SHA256 em hexadecimal>
// sobre o texto "id:<data.id>;request-id:<x-request-id>;ts:<ts>;" (data.id é o da URL, em minúsculas).
//
// Mesmo com a assinatura certa, a API não confia no conteúdo do aviso: ela consulta o pagamento no Mercado Pago com o
// próprio token. A assinatura só impede que qualquer um faça a API consultar o Mercado Pago à toa.
public class AssinaturaDoMercadoPago {

    private final byte[] segredo;

    public AssinaturaDoMercadoPago(String segredo) {
        this.segredo = segredo.getBytes(StandardCharsets.UTF_8);
    }

    // Sem segredo configurado, nenhuma assinatura é válida
    public boolean valida(String dataId, String requestId, String cabecalho) {
        if (segredo.length == 0 || dataId == null || requestId == null || cabecalho == null) return false;
        String ts = null;
        String v1 = null;
        for (String parte : cabecalho.split(",")) {
            String[] chaveValor = parte.trim().split("=", 2);
            if (chaveValor.length != 2) continue;
            if (chaveValor[0].equals("ts")) ts = chaveValor[1];
            if (chaveValor[0].equals("v1")) v1 = chaveValor[1];
        }
        if (ts == null || v1 == null) return false;
        String texto = "id:" + dataId.toLowerCase() + ";request-id:" + requestId + ";ts:" + ts + ";";
        byte[] esperado = hmac(texto);
        byte[] recebido;
        try {
            recebido = HexFormat.of().parseHex(v1);
        } catch (IllegalArgumentException naoEHexadecimal) {
            return false;
        }
        // comparação em tempo constante: o tempo da resposta não revela quantos caracteres acertaram
        return MessageDigest.isEqual(esperado, recebido);
    }

    byte[] hmac(String texto) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(segredo, "HmacSHA256"));
            return mac.doFinal(texto.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 indisponível", e);
        }
    }
}
