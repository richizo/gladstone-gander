<p align="center">
  <img src="docs/images/logo.png" alt="Gladstone Gander" width="520">
</p>

<p align="center">
  <a href="https://scorecard.dev/viewer/?uri=github.com/richizo/gladstone-gander"><img src="https://api.scorecard.dev/projects/github.com/richizo/gladstone-gander/badge" alt="OpenSSF Scorecard"></a>
  <a href="https://www.bestpractices.dev/projects/18633"><img src="https://www.bestpractices.dev/projects/18633/badge" alt="OpenSSF Best Practices"></a>
  <a href="https://github.com/richizo/gladstone-gander/actions/workflows/ci.yml"><img src="https://github.com/richizo/gladstone-gander/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI"></a>
  <a href="https://app.bitrise.io/app/011c1d27-25a5-40c3-892a-9a9a83837333"><img src="https://app.bitrise.io/app/011c1d27-25a5-40c3-892a-9a9a83837333/status.svg?token=bpFAYhJDL0HMbs2uvWYx2w&amp;branch=main" alt="Bitrise"></a>
  <a href="https://github.com/richizo/gladstone-gander/actions/workflows/codeql.yml"><img src="https://github.com/richizo/gladstone-gander/actions/workflows/codeql.yml/badge.svg?event=push" alt="CodeQL"></a>
  <a href="https://github.com/richizo/gladstone-gander/actions/workflows/osv-scanner.yml"><img src="https://github.com/richizo/gladstone-gander/actions/workflows/osv-scanner.yml/badge.svg?branch=main" alt="OSV-Scanner"></a>
  <a href="https://github.com/richizo/gladstone-gander/actions/workflows/zizmor.yml"><img src="https://github.com/richizo/gladstone-gander/actions/workflows/zizmor.yml/badge.svg?branch=main" alt="zizmor"></a>
</p>

Site: <https://richizo.github.io/gladstone-gander/>

App Android que lê os avisos de compra dos apps que você escolher. Funciona sozinho; quem quiser poderá
ligá-lo a um [servidor próprio](#servidor-opcional), que no fim do projeto grava as compras em uma planilha.
Uso pessoal, instalado por APK.

> **Estado:** o app captura, lista, exporta amostras e já lê avisos de três bancos. O envio a um
> servidor é opcional e vem desligado. Veja o [roteiro](#roteiro).

## Como funciona

```mermaid
flowchart LR
    A[Aviso] --> B{App marcado<br>e com R$?}
    B -- não --> X[Descartado]
    B -- sim --> C{Código, senha<br>ou mensagem?}
    C -- sim --> X
    C -- não --> D[(Banco local)]
    D --> E[Tela]
    E --> F[Exportação mascarada]
```

Dos descartados fica só a contagem por app e motivo, sem o texto. Avisos sem R$ de apps
não marcados e resumos de grupo não são contados.

## Privacidade

- A internet serve para procurar e baixar atualização no GitHub e, só se você configurar um servidor,
  para enviar os campos lidos a ele. A procura ao abrir o
  app (uma vez por dia) vem desligada; sem ela, o app só conecta quando você procura ou baixa
  uma atualização. O GitHub vê seu endereço IP.
- Sem servidor configurado, nada é enviado: dos avisos só sai o que você exportar. Com um, saem tipo,
  banco, valor, nome, parcelas e data, nunca o texto completo (o nome é tirado dele ou, no Google Wallet, do título). Cada envio leva
  também o token e a assinatura do aparelho e o horário, e o servidor vê seu endereço IP. Endereço `http://` é aceito, com aviso:
  a rede consegue ler o token e os dados.
- Só guarda texto dos apps marcados na tela, e a lista começa vazia. Os avisos dos demais
  apps são examinados em memória, e dos que têm R$ fica a contagem.
- Avisos com código, senha, PIN ou token são descartados, assim como mensagens.
- O texto capturado fica no aparelho, sem backup do Android.
- Na versão release a tela não aparece em capturas nem nos apps recentes.
- A exportação zera números longos, CPF, e-mail e chave Pix, e mostra uma prévia editável.
  **Nomes e endereços não são mascarados:** apague-os na prévia.

O filtro é por palavras e pode errar. Confira os descartados de tempos em tempos.

## Instalação

**[Baixar o APK mais recente](https://github.com/richizo/gladstone-gander/releases/latest/download/app-release.apk)** e abrir no celular (Android 11 ou mais novo).
[Notas da versão](https://github.com/richizo/gladstone-gander/releases/latest).

**Primeira vez? Siga o [guia de instalação passo a passo](HELP.md)** (Play Protect, permissões e bateria).

Para conferir que o arquivo saiu deste repositório (`gh` 2.67 ou mais novo, com login; veja também
[como verificar](https://richizo.github.io/gladstone-gander/)):

```bash
gh attestation verify app-release.apk -R richizo/gladstone-gander \
  --signer-workflow richizo/gladstone-gander/.github/workflows/release.yml \
  --source-ref refs/heads/main
```

### Compilar você mesmo

Precisa de JDK 17 ou mais novo, Android SDK (plataforma 37) e `adb`.
O aparelho precisa ter Android 11 ou mais novo, com **Depuração USB** ligada.

```bash
git clone https://github.com/richizo/gladstone-gander.git
cd gladstone-gander/android
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew :app:assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

Compilado assim, o APK é assinado com a chave de debug da sua máquina. Para trocar entre ele
e o APK publicado é preciso desinstalar, e o histórico do app se perde.

## Primeiro uso

Escolha os apps, libere o acesso às notificações e tire a restrição de bateria. O passo a
passo está no [HELP.md](HELP.md).

## Exportar amostras

**Exportar amostras** → revise o texto → **Salvar arquivo**. O `.gitignore` ignora
`amostras*.json`; só amostras revisadas e com dados fictícios devem ir para o repositório.

O arquivo é um JSON com uma lista de avisos:

```json
[
  {
    "app": "com.exemplo.banco",
    "titulo": "Compra aprovada",
    "texto": "Compra de R$ 59,90 em PADARIA EXEMPLO",
    "textoLongo": "",
    "linhas": []
  }
]
```

## Servidor (opcional)

**Você não precisa de servidor para usar o app.** Capturar, listar e exportar avisos funciona só no
celular. O servidor é para quem quer que as compras saiam do aparelho, para aplicar as regras de lançamento
e, mais adiante, preencher a planilha.

| | Só o app | App + servidor |
|---|---|---|
| Captura, lista e exportação | ✅ | ✅ |
| Dados dos avisos saem do celular | não | os campos lidos (tipo, banco, valor, nome, parcelas, data), token, assinatura e horário do aparelho |
| O que você precisa | o APK | o APK e um servidor seu |

O servidor deste repositório roda no plano gratuito da Cloudflare e da Neon. O app não fica preso a ele:
você informa o endereço, e o formato esperado está em [`server/src/event.ts`](server/src/event.ts).

O código fica em `server/` e usa [Bun](https://bun.sh). Os testes e a demonstração usam um Postgres em
memória e eventos inventados.

```bash
cd server
bun install --frozen-lockfile
bun test
bun run demo
```

Proteções já implementadas no servidor. No app, as chaves ficam no Android Keystore:

- Só HTTPS. O app aceita `http://` para outros servidores, mas este recusa, e o token já terá passado aberto.
- Cada aparelho tem um token e assina o envio; o servidor confere com a chave pública dele.
- Quem grava não lê: a leitura usa outro token.
- Nomes cifrados no banco (AES-GCM), presos aos demais campos da linha.
- Conteúdo cifrado além do HTTPS, opcional.

A limpeza apaga o evento 13 meses depois da compra (ou da última parcela); o prazo muda com
`RETENTION_MONTHS`, de 1 a 120. Ela roda no próprio Worker, depois
de um envio aceito, sem usar os agendamentos da conta. Sem envios,
nada é apagado: o que venceu sai no primeiro envio aceito depois.

Para publicar o seu (Cloudflare Workers e Postgres na Neon, ambos
com plano gratuito):

1. Na Neon, crie o projeto e guarde o endereço de conexão do dono em um arquivo que só você leia
   (`chmod 600`), fora do repositório.
2. Prepare o banco. O comando cria a tabela e dois usuários de privilégio mínimo, e grava os segredos em
   `~/.config/gladstone-gander/server-secrets.json`:

   ```bash
   cd server
   bun install --frozen-lockfile
   bun run setup caminho/do/arquivo
   ```

3. Publique e envie os segredos (entre um e outro o Worker responde 500):

   ```bash
   bunx wrangler login
   bun run deploy
   bunx wrangler secret bulk ~/.config/gladstone-gander/server-secrets.json
   ```

4. Troque a senha do dono na Neon (o Worker usa outros usuários) e apague o arquivo do passo 1.

Guarde uma cópia do arquivo de segredos em um cofre cifrado, fora da máquina: ele abre o banco, e sem a
chave dos nomes eles se perdem. Rodar o `setup` de novo mantém tudo; com `--trocar-senhas`, reenvie os
segredos em seguida.

Nenhum envio é aceito até cadastrar o celular. Em **Servidor (opcional)**, salve o endereço: o app mostra
um código de cadastro, que não é
secreto (leva a chave pública e o resumo do token), e uma conferência, que deve ser igual à que o comando
mostra antes de pedir confirmação. Publique a versão atual antes do primeiro cadastro (`bun run deploy`):
o Worker antigo não entende a lista nova. Em `server/`, com o `wrangler login` feito:

```bash
bun run cadastrar <código>
bun run cadastrar --listar
bun run cadastrar --remover <id>   # revoga o acesso do aparelho
```

Para a cifra extra, cole no app o conteúdo de `~/.config/gladstone-gander/server-public-key.txt`.

O arquivo de segredos é a origem da lista: atualize a cópia do cofre depois de cadastrar ou remover, ou uma
cópia antiga pode devolver o acesso a um aparelho removido.

A leitura usa o token de `READERS`: `GET /entries/2027-03` traz o mês, e `GET /entries`, os últimos 200
eventos. No banco, valor, banco e data ficam legíveis; só o nome é cifrado. O histórico de restauração da
Neon pode guardar por um tempo o que a limpeza apagou.

## Dúvidas, erros e sugestões

Abra uma [issue](https://github.com/richizo/gladstone-gander/issues). Para mudar o código,
veja [CONTRIBUTING.md](CONTRIBUTING.md).

## Desenvolvimento

```bash
cd android
./gradlew :app:testDebugUnitTest :app:lintDebug
```

```text
android/app/src/main/kotlin/io/github/richizo/gander/
├─ capture/   serviço de notificações e filtro
├─ data/      Room e preferências
├─ export/    mascaramento e JSON
└─ ui/        telas em Compose
```

O build debug permite capturas de tela. Use-o só com dados fictícios.

## Publicar uma versão

1. Em `android/app/build.gradle.kts`, aumente `versionName` (major.minor.patch) e `versionCode`.
2. Leve a mudança para a `main`.
3. Em **Actions → Release → Run workflow**, marque **publish** para publicar na hora. Sem
   marcar, fica um rascunho para revisar.

O workflow só roda na `main` protegida, confere o certificado e o `versionCode`, e anexa o
atestado de origem. A chave de assinatura fica nos secrets do environment `android-release`.

## Roteiro

| Fase | O quê | Situação |
|---|---|---|
| 1 | Capturar, listar e exportar avisos | ✅ pronto |
| 2 | Leitura por banco (tabela abaixo) | 🟡 em andamento |
| 3 | Servidor (Cloudflare Worker + Postgres na Neon): recebe os campos já lidos, aplica as regras de lançamento e só registra o que lançaria | ✅ no ar |
| 4 | Gravação na planilha | ⬜ |
| 5 | App: enviar ao servidor que você configurar (opcional) | 🟡 falta testar no celular |
| 6 | Conferência contra as faturas | ⬜ |

Também está nos planos criar regras de leitura tocando nas palavras de um aviso.

### Bancos

| Origem | Avisos lidos | Testado no celular |
|---|---|---|
| Itaú | compra à vista, compra parcelada, Pix enviado | ✅ |
| PAN | Pix enviado | ⬜ falta confirmar |
| Neon | Pix enviado (o aviso não diz quem recebeu) | ⬜ falta confirmar |
| C6 | — | falta amostra |
| PicPay | — | falta amostra |
| Google Wallet | compra no cartão PAN | ⬜ falta confirmar |

Falta amostra da compra no cartão no app do PAN e do Neon: hoje a do PAN só é lida pelo Wallet. Se quiser ajudar, veja
[Exportar amostras](#exportar-amostras) e use só dados fictícios.

## Limitações conhecidas

- Duas compras idênticas em menos de um minuto podem virar uma. O mesmo vale, em qualquer
  intervalo, para apps que reaproveitam o mesmo aviso e o mesmo horário.
- A tela mostra a última conexão do serviço, não se ele está conectado agora.
- Ainda não há testes automáticos do banco local nem do serviço.

## Licença

[MIT](LICENSE). Falhas de segurança: veja [SECURITY.md](SECURITY.md).
