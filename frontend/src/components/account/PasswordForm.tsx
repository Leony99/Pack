import { useState, type FormEvent } from "react";
import { Link } from "@tanstack/react-router";
import { PageLayout } from "@/components/layout/PageLayout";
import { FormField } from "@/components/common/FormField";
import { Button } from "@/components/ui/button";
import { recoverPassword, resetPassword, SENHA_MAXIMA, SENHA_MINIMA, USA_API } from "@/lib/api";

/**
 * Recuperação de senha em duas telas: pedir o link por e-mail (/login/recuperar) e definir a nova
 * senha com o token do link (/login/redefinir, com reset=true).
 * Com a API, o link chega de verdade por e-mail (vale 30 minutos e uma vez só), e a mensagem depois
 * do pedido é a mesma exista a conta ou não. Na demonstração, nada é enviado.
 */
export function PasswordForm({ reset = false, token = "" }: { reset?: boolean; token?: string }) {
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [pronto, setPronto] = useState(false);

  async function enviar(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const campos = new FormData(e.currentTarget);
    setBusy(true);
    setError("");
    try {
      if (reset) {
        if (campos.get("password") !== campos.get("confirm"))
          throw new Error("As senhas não coincidem.");
        await resetPassword(String(campos.get("password")), token);
        setMessage(
          USA_API
            ? "Senha alterada. Entre com a nova senha."
            : "Redefinição simulada. Nenhuma senha real foi alterada.",
        );
      } else {
        await recoverPassword(String(campos.get("email")));
        setMessage(
          USA_API
            ? "Se este e-mail tiver uma conta, enviamos um link para criar uma nova senha. Ele vale por 30 minutos. Confira também a caixa de spam."
            : "Solicitação simulada. Nenhum e-mail foi enviado.",
        );
      }
      setPronto(true);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Tente novamente.");
    } finally {
      setBusy(false);
    }
  }

  // aberto sem o token (link cortado ou digitado à mão): não há o que redefinir
  if (reset && !token)
    return (
      <PageLayout title="NOVA SENHA" eyebrow="CONTA">
        <div className="mx-auto max-w-md space-y-5 border border-ink/10 p-6 md:p-8">
          <p className="text-sm">Este link de nova senha está incompleto. Peça um novo.</p>
          <Button asChild>
            <Link to="/login/recuperar">PEDIR UM NOVO LINK</Link>
          </Button>
        </div>
      </PageLayout>
    );

  return (
    <PageLayout title={reset ? "NOVA SENHA" : "RECUPERAR SENHA"} eyebrow="CONTA">
      <form
        className="mx-auto max-w-md space-y-5 border border-ink/10 p-6 md:p-8"
        onSubmit={enviar}
      >
        {!USA_API && (
          <p className="text-xs text-muted-foreground">
            AMBIENTE DEMONSTRATIVO — não use uma senha pessoal.
          </p>
        )}
        {!pronto &&
          (reset ? (
            <>
              <FormField
                label="Nova senha"
                name="password"
                type="password"
                minLength={SENHA_MINIMA}
                maxLength={SENHA_MAXIMA}
                required
                autoComplete="new-password"
              />
              <FormField
                label="Confirmar senha"
                name="confirm"
                type="password"
                minLength={SENHA_MINIMA}
                maxLength={SENHA_MAXIMA}
                required
                autoComplete="new-password"
              />
            </>
          ) : (
            <>
              <p className="text-sm text-muted-foreground">
                Informe o e-mail da sua conta. Enviamos um link para você criar uma nova senha.
              </p>
              <FormField label="E-mail" name="email" type="email" required autoComplete="email" />
            </>
          ))}
        {error && (
          <p role="alert" className="text-sm">
            {error}
          </p>
        )}
        {message && (
          <p role="status" className="text-sm">
            {message}
          </p>
        )}
        {!pronto && (
          <Button disabled={busy}>
            {busy ? "AGUARDE..." : reset ? "SALVAR NOVA SENHA" : "ENVIAR LINK"}
          </Button>
        )}
        {/* link vencido ou já usado: o caminho é pedir outro */}
        {reset && error && (
          <Button asChild variant="outline">
            <Link to="/login/recuperar">PEDIR UM NOVO LINK</Link>
          </Button>
        )}
        {message && !reset && !USA_API && (
          <Button asChild variant="outline">
            <Link to="/login/redefinir" search={{ token: "demo" }}>
              VER REDEFINIÇÃO DEMONSTRATIVA
            </Link>
          </Button>
        )}
        <Button asChild variant={pronto && reset ? "default" : "link"}>
          <Link to="/login">{pronto && reset ? "ENTRAR" : "VOLTAR AO LOGIN"}</Link>
        </Button>
      </form>
    </PageLayout>
  );
}
