import { describe, expect, it } from "vitest";
import { cpfValido, formatarCpf, numerosDoCpf } from "./cpf";

describe("cpf", () => {
  it("confere os dígitos verificadores", () => {
    expect(cpfValido("529.982.247-25")).toBe(true);
    expect(cpfValido("52998224725")).toBe(true);
    expect(cpfValido("529.982.247-24")).toBe(false);
    expect(cpfValido("111.111.111-11")).toBe(false);
    expect(cpfValido("5299822472")).toBe(false);
  });

  it("formata enquanto digita e guarda só os números", () => {
    expect(formatarCpf("529")).toBe("529");
    expect(formatarCpf("5299")).toBe("529.9");
    expect(formatarCpf("5299822")).toBe("529.982.2");
    expect(formatarCpf("52998224725")).toBe("529.982.247-25");
    expect(formatarCpf("529.982.247-2512")).toBe("529.982.247-25");
    expect(numerosDoCpf("529.982.247-25")).toBe("52998224725");
  });
});
