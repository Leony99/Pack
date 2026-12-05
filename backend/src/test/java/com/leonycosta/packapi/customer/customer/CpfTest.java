package com.leonycosta.packapi.customer.customer;

import com.leonycosta.packapi.exception.ParametroInvalidoException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CpfTest {

    @Test
    void aceitaComOuSemPontosEGuardaSoOsNumeros() {
        assertThat(Cpf.numeros("529.982.247-25")).isEqualTo("52998224725");
        assertThat(Cpf.numeros("52998224725")).isEqualTo("52998224725");
        assertThat(Cpf.numeros("111.444.777-35")).isEqualTo("11144477735");
    }

    @Test
    void recusaDigitoErradoTamanhoErradoENumerosIguais() {
        for (String invalido : new String[]{"529.982.247-24", "5299822472", "111.111.111-11", "abc", "", null}) {
            assertThatThrownBy(() -> Cpf.numeros(invalido)).as(String.valueOf(invalido))
                    .isInstanceOf(ParametroInvalidoException.class);
        }
    }
}
