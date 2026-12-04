// O CPF de quem recebe, que a etiqueta do envio exige. A API confere de novo; aqui é só para avisar
// antes de mandar.

/** Só os números do CPF. */
export function numerosDoCpf(cpf: string): string {
  return cpf.replace(/\D/g, "");
}

/** Confere os dois dígitos verificadores (e recusa os de números todos iguais, como 111.111.111-11). */
export function cpfValido(cpf: string): boolean {
  const n = numerosDoCpf(cpf);
  if (n.length !== 11 || /^(\d)\1{10}$/.test(n)) return false;
  const digito = (ate: number) => {
    let soma = 0;
    for (let i = 0; i < ate; i++) soma += Number(n[i]) * (ate + 1 - i);
    const resto = (soma * 10) % 11;
    return resto === 10 ? 0 : resto;
  };
  return digito(9) === Number(n[9]) && digito(10) === Number(n[10]);
}

/** Formata enquanto o cliente digita: 529.982.247-25. */
export function formatarCpf(cpf: string): string {
  const n = numerosDoCpf(cpf).slice(0, 11);
  return n
    .replace(/^(\d{3})(\d)/, "$1.$2")
    .replace(/^(\d{3})\.(\d{3})(\d)/, "$1.$2.$3")
    .replace(/\.(\d{3})(\d{1,2})$/, ".$1-$2");
}
