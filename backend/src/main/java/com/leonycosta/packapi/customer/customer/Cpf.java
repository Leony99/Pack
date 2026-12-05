package com.leonycosta.packapi.customer.customer;

import com.leonycosta.packapi.exception.ParametroInvalidoException;

// O CPF do cliente, que a etiqueta do envio exige. Aceita com ou sem pontos e traço e guarda só os 11 números,
// depois de conferir os dois dígitos verificadores (e recusar os de números todos iguais, como 111.111.111-11).
public final class Cpf {

    private Cpf() {
    }

    // Os 11 números do CPF, ou ParametroInvalidoException (400) se ele não for válido
    public static String numeros(String cpf) {
        String numeros = cpf == null ? "" : cpf.replaceAll("[.\\-\\s]", "");
        if (!valido(numeros)) {
            throw new ParametroInvalidoException("CPF inválido: confira os números");
        }
        return numeros;
    }

    static boolean valido(String numeros) {
        if (!numeros.matches("\\d{11}") || numeros.chars().distinct().count() == 1) return false;
        return digito(numeros, 9) == numeros.charAt(9) - '0' && digito(numeros, 10) == numeros.charAt(10) - '0';
    }

    // o dígito verificador da posição `ate`, calculado com os números antes dela
    private static int digito(String numeros, int ate) {
        int soma = 0;
        for (int i = 0; i < ate; i++) {
            soma += (numeros.charAt(i) - '0') * (ate + 1 - i);
        }
        int resto = soma * 10 % 11;
        return resto == 10 ? 0 : resto;
    }
}
