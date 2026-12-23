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

App Android que lê os avisos de compra dos apps que você escolher e, no fim do projeto,
os grava em uma planilha. Uso pessoal, instalado por APK.

> **Estado:** fase 1. O app captura, lista e exporta amostras. Ainda **não envia nada**
> e ainda não foi testado em um aparelho.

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

- Sem permissão de internet.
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

1. **Acesso a notificações:** libere o Gander. No Android 13 ou mais novo, se o item estiver
   bloqueado, abra as informações do app e toque em **Permitir configurações restritas**.
2. **Escolher apps:** marque bancos e carteiras.
3. **Bateria:** em Xiaomi, ligue a inicialização automática, escolha **Sem restrições**
   na economia de bateria e trave o app nos recentes.
4. Faça uma compra e confira a lista.

Se o app do banco não aparecer na lista, espere uma compra: quem manda aviso com R$
passa a aparecer nos descartados e na escolha de apps.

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

## Próximas fases

1. ~~Capturar e exportar~~
2. Regras por banco, criadas tocando nas palavras de um aviso
3. Envio em JSON para um servidor configurável
4. Gravação na planilha
5. Conferência contra as faturas

## Limitações conhecidas

- Duas compras idênticas em menos de um minuto podem virar uma. O mesmo vale, em qualquer
  intervalo, para apps que reaproveitam o mesmo aviso e o mesmo horário.
- A tela mostra a última conexão do serviço, não se ele está conectado agora.
- Ainda não há testes automáticos do banco local nem do serviço.

## Licença

[MIT](LICENSE). Falhas de segurança: veja [SECURITY.md](SECURITY.md).
