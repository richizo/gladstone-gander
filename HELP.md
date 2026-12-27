# Como instalar o Gander no Android

Guia passo a passo. Também disponível no [site](https://richizo.github.io/gladstone-gander/instalar.html).

Você precisa de um celular com Android 11 ou mais novo. Os nomes dos menus mudam um pouco
de um fabricante para outro; os daqui são os mais comuns.

## 1. Baixar e instalar

1. No celular, baixe o [APK mais recente](https://github.com/richizo/gladstone-gander/releases/latest/download/app-release.apk).
   Baixe só por este link.
2. Toque no arquivo baixado.
3. Se o Android pedir, permita que o navegador **instale apps desconhecidos**, volte e toque
   em **Instalar**.
4. Depois de instalar, desligue essa permissão do navegador.

## 2. Se o Play Protect bloquear

Só faça esta parte se a instalação for bloqueada. Primeiro veja se o aviso tem **Mais detalhes** →
**Instalar mesmo assim**: nesse caso não precisa desligar nada.

> **Atenção:** o Play Protect protege o celular contra apps maliciosos. Desligue apenas para
> instalar este APK, baixado pelo link acima, e **ligue de novo logo em seguida**.

1. Abra a **Play Store** e toque na sua foto, no canto superior.
2. Toque em **Play Protect** e depois na **engrenagem**.
3. Desligue **Verificar apps com o Play Protect**.
4. Instale o APK.
5. **Volte ao mesmo lugar e ligue o Play Protect.**

A tela inicial mostra o andamento (**Configuração: 1 de 3**) e marca com ✓ o que já está
pronto. Quando tudo estiver certo, aparece **✓ Tudo pronto**.

## 3. Escolher os apps

1. Abra o **Gander** e toque no cartão **Apps escolhidos**.
2. Marque só os bancos e carteiras que avisam suas compras.

## 4. Liberar o acesso às notificações

Essa permissão deixa o app ver **todas** as notificações do celular. O Gander só guarda o texto
dos apps que você marcou. A internet é usada para as atualizações e, só se você configurar um servidor, para enviar os campos lidos. Se o endereço for `http://`, quem estiver na rede pode ler o token e os dados.

No Android 11 ou 12, basta ligar (passo 1 abaixo). No Android 13 ou mais novo, o sistema bloqueia
essa permissão em apps instalados por fora da loja; aí a ordem importa.

1. No Gander, toque no cartão **Acesso a notificações** e tente ligar o Gander. O botão vai estar
   desativado ou aparecer um aviso de **configuração restrita**. Volte.
2. Abra **Configurações** → **Apps** → **Gander**. Em alguns celulares, o app está dentro de
   **Gerenciar apps**.
3. Toque em **⋮**, no canto superior, e em **Permitir configurações restritas**. Essa opção
   costuma aparecer só depois do passo 1.
4. Confirme com PIN ou digital.
5. Volte ao Gander, toque no cartão **Acesso a notificações** e ligue.

O cartão deve passar a mostrar **✓ Acesso a notificações**.

## 5. Impedir que o celular feche o app

No Gander, toque no cartão **Bateria e início automático**. Na tela que abrir:

1. **Economia de bateria** (ou **Bateria**): escolha **Sem restrições**.
2. Se o seu celular tiver a opção **Início automático em segundo plano** (o nome pode variar),
   ligue para o Gander. Ela costuma ficar em **Configurações** → **Apps**.
3. Abra os apps recentes, segure o cartão do Gander e toque no **cadeado**.

Depois volte ao Gander. O app não consegue saber se o início automático está ligado: se o
cartão continuar com ✗ e você já fez os passos, toque em **Já configurei bateria e
início automático**.

## 6. Testar

Faça uma compra e abra o Gander. Ela deve aparecer em **Capturados**.

## Atualizar

No cartão **Atualização**, toque em **Procurar agora**. Para ele procurar ao ser aberto, no
máximo uma vez por dia, ligue a chave do cartão. Quando houver versão nova, toque em
**Baixar e instalar**. Na primeira vez o Android pede para permitir que o Gander instale apps:
permita, volte e toque de novo. O Play Protect pode pedir confirmação.
Depois, se quiser, desligue essa permissão do Gander nas configurações.

Quem está em uma versão anterior à 0.4.0 precisa baixar pelo link do passo 1 mais uma vez.

## Problemas comuns

| O que acontece | O que fazer |
|---|---|
| A compra não aparece | Confira se os três cartões da tela inicial estão com ✓ e se o app do banco está marcado. Se estiver tudo certo, reinicie o celular, abra o Gander, confira os cartões de novo e teste com um novo aviso. |
| O banco não está na lista de apps | Faça uma compra: quem avisa um valor em R$ passa a aparecer. |
| Parou de capturar depois de um tempo | Refaça o passo 5 e abra o Gander uma vez. |
| Não atualiza por cima | Se você compilou o app, desinstale antes. O histórico se perde. |

Não resolveu? Abra uma [issue](https://github.com/richizo/gladstone-gander/issues) com o modelo
do celular e a versão do Android. **Não anexe avisos do banco com dados reais.**
