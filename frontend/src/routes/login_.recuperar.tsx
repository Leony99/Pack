import { createFileRoute } from "@tanstack/react-router";
import { PasswordForm } from "@/components/account/PasswordForm";
import { pageHead } from "@/lib/metadata";
export const Route = createFileRoute("/login_/recuperar")({
  head: () =>
    pageHead("Recuperar senha", "Receba por e-mail um link para criar uma nova senha PACK.", {
      robots: "noindex, nofollow",
    }),
  component: Page,
});
function Page() {
  return <PasswordForm />;
}
