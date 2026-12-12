/* Nós Dois: dados do responsável (controlador, pela LGPD).
   ESTE É O ÚNICO LUGAR PARA PREENCHER. As páginas /privacidade e /termos, o painel /admin
   e o servidor leem daqui. Enquanto os campos obrigatórios estiverem vazios:
   - as páginas não mostram colchetes nem dados inventados, só um aviso neutro;
   - o painel /admin mostra um alerta e o servidor registra um aviso no log de produção;
   - `npm run check` (em nos-dois/) falha listando o que falta. */
(function (root) {
  var LEGAL = {
    nome: "",            // obrigatório: nome completo (pessoa física) ou razão social
    documento: "",       // obrigatório: CPF ou CNPJ, como deve aparecer
    email: "",           // obrigatório: e-mail para pedidos dos titulares e arrependimento
    encarregado: "",     // opcional: nome do encarregado (DPO), se houver
    provedorEmail: ""    // opcional: serviço de envio do e-mail de recuperação (ex.: "Resend"), se ativado
  };
  var obrigatorios = ["nome", "documento", "email"];
  LEGAL.faltando = obrigatorios.filter(function (k) { return !String(LEGAL[k] || "").trim(); });
  LEGAL.completo = LEGAL.faltando.length === 0;
  if (typeof module === "object" && module.exports) module.exports = LEGAL;
  else root.ND_LEGAL = LEGAL;
})(this);
