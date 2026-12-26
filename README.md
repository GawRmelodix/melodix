# Melodix

Converte partitura (print `.png`/`.jpg` ou `.pdf`) em um script AutoHotkey v2 que toca a música em pianos virtuais de jogos. A conversão roda no seu computador.

## Baixar

**No celular Android, baixe os dois:**

### 📱 [Baixar o Melodix Mobile](https://github.com/GawRmelodix/melodix/releases/latest/download/melodix-mobile.apk)

Lê PDF, print ou MIDI no próprio celular e prepara a música. Android 8 ou mais novo, 255 MB.

### 🎹 [Baixar o valkey-luz](https://github.com/GawRmelodix/melodix/releases/latest/download/valkey-luz.apk)

Toca a música no piano do jogo. Android 11 ou mais novo, 2 MB. Precisa ser ativado na primeira vez: [veja o passo a passo com prints](#ativar-o-valkey-luz).

**No computador com Windows:**

### 💻 [Baixar o Melodix para PC](https://github.com/GawRmelodix/melodix/releases/latest/download/Melodix.zip)

Converte print, PDF e MIDI e toca no jogo. 398 MB.

Os links baixam sempre a versão mais nova. As novidades ficam em [*Releases*](https://github.com/GawRmelodix/melodix/releases/latest).

<!-- guias -->
**📌 Tutoriais com prints:** [no celular](https://github.com/GawRmelodix/melodix#usar-no-celular) · [ativar o valkey-luz](https://github.com/GawRmelodix/melodix#ativar-o-valkey-luz) · [no computador](https://github.com/GawRmelodix/melodix#usar-o-programa-pronto-windows)

## ⚠️ A música saiu MUITO (mas MUITO) diferente?

> [!CAUTION]
> **Se saiu MUITO, mas MUITO diferente, o erro foi SEU, não do aplicativo.** A gente se empenhou ao máximo pela fidelidade, até em celular batata. O app toca o arquivo que você deu: se o arquivo está errado, a música sai errada.

**Antes de reclamar, confira da fonte até o aplicativo, nesta ordem:**

1. **Na fonte:** aperte o play no site de onde você tirou a música. Já está diferente lá? É outra versão ou outro arranjo. Procure outro.
2. **No arquivo:** é mesmo a música certa, para piano? O print está nítido, reto, com a folha branca e com **todas as páginas, na ordem**? Se tiver o MIDI, prefira o MIDI: ele não passa pela leitura da partitura.
3. **No aplicativo:** ouça antes de ir para o jogo (**Ouvir antes** no valkey-luz, **Ver no piano** no PC). O campo **BPM** está vazio? Um número errado ali muda a velocidade da música toda.
4. **No jogo:** toque uma das 4 músicas do **test drive**. Saiu certa? Então o app está funcionando, e o problema está no seu arquivo.

**E no batata?** Testamos em um Galaxy A05 rodando o jogo a uns 33 FPS: saíram as 1407 notas de *It's Been So Long*, com o ritmo um pouco menos firme que em um celular forte. Abaixo de 30 FPS, o valkey-luz toca menos notas nas partes cheias, para não travar.

Uma nota ou outra errada é diferente: a leitura de print e de PDF pode falhar. Conferiu os quatro passos e continua errado? Aí sim, [abra uma *Issue*](https://github.com/GawRmelodix/melodix/issues/new) com o link da música e o modelo do seu aparelho.

<!-- fim dos guias -->

## Usar no celular

1. Baixe o **Melodix Mobile** e o **valkey-luz** pelos links lá em cima.
2. Abra cada arquivo e toque em **Instalar**. Se o celular pedir, permita que o navegador ou o gerenciador de arquivos instale apps.
3. Se o Google Play Protect disser *A verificação do app é recomendada*, toque em **Verificar app**. Quando aparecer *Este app parece seguro*, toque em **Instalar**.
4. No Melodix Mobile, escolha o PDF, o print ou o MIDI e toque em **Abrir no valkey-luz**.
5. No valkey-luz, toque em **Ativar** na primeira vez (veja abaixo) e depois em **Tocar no jogo**.
6. Sente no piano do jogo. Se o jogo perguntar *Mobile* ou *Desktop*, espere um instante: o valkey-luz escolhe *Mobile* por você. Se já estava no *Desktop*, a música toca nele também. Depois aperte **Tocar** na barrinha. O jogo guarda a escolha: para trocar, saia do mapa e entre de novo. Deixe a música pronta antes de sentar: se você ficar uns 25 segundos fora do Roblox, ele pode tirar você do mapa.

O Melodix Mobile funciona do Android 8 para cima, e o valkey-luz, do Android 11 para cima. Os dois precisam do *Android System WebView* atualizado.

Se o Play Protect bloquear algum dos dois, não o desligue: abra uma *Issue* neste repositório com o texto do aviso e o modelo do celular.

### Passo a passo com prints

<img src="tutorial/celular-1.png" width="480" alt="Passo 1: No valkey-luz, comece pelo test drive: escolha uma das 4 músicas que já vêm no app.">

<img src="tutorial/celular-2.png" width="480" alt="Passo 2: Toque em Ouvir antes. Funciona na hora, sem ativar nada.">

<img src="tutorial/celular-3.png" width="480" alt="Passo 3: Toque em Tocar no jogo. No Roblox, sente no piano, aperte Tocar na barrinha e tire as mãos da tela.">

<img src="tutorial/celular-4.png" width="480" alt="Passo 4: Para trocar de música sem sair do jogo, toque no símbolo de música da barrinha. O coração favorita, e a favorita sobe para o alto da lista. A lixeira tira só do app.">

<img src="tutorial/celular-5.png" width="480" alt="Passo 5: Para converter a sua, escolha o PDF, o print ou o MIDI no Melodix Mobile e toque em Abrir no valkey-luz. Ela fica guardada na aba Histórico.">

### Ativar o valkey-luz

O Android não deixa um app tocar na tela de outro sem autorização. O valkey-luz recebe essa autorização pela **Depuração por Wi-Fi**, uma opção do próprio Android. Não precisa de computador, só do Wi-Fi ligado. O app abre cada tela e vai dizendo o que fazer:

<img src="tutorial/passo-1.png" width="480" alt="Passo 1: Ligue o Wi-Fi e toque em Ativar. Se pedir notificações, toque em Permitir. Depois toque em Abrir a tela.">

<img src="tutorial/passo-2.png" width="480" alt="Passo 2: Toque 7 vezes em Número de compilação. No Samsung, entre antes em Informações do software. No Xiaomi, o nome é Versão do sistema. Depois volte ao valkey-luz e toque em Ativar de novo.">

<img src="tutorial/passo-3.png" width="480" alt="Passo 3: Desça até Depuração por Wi-Fi, ligue o botão e toque no nome. Em Xiaomi, Redmi e POCO, ligue também Depuração USB e Depuração USB (Configurações de segurança).">

<img src="tutorial/passo-4.png" width="480" alt="Passo 4: Toque em Parear o dispositivo com um código de pareamento. Decore os 6 números e não feche a janela.">

<img src="tutorial/passo-5.png" width="480" alt="Passo 5: Puxe a barra de cima. No aviso do valkey-luz, toque na setinha, depois em Digitar o código, escreva os 6 números e toque em Enviar.">

Deixe a depuração ligada enquanto joga: em alguns celulares, desligá-la para a música. Quando terminar, pode desligar. Se o celular reiniciar, toque em **Ativar** e ligue a depuração de novo; quase sempre o código não é mais pedido.

**Em celular Samsung**, o *Bloqueador automático* não deixa o valkey-luz funcionar. Se você só o pausar por 30 minutos, ele volta sozinho e a música para. Dá para desativá-lo em *Configurações > Segurança e privacidade > Bloqueador automático*. Ele é uma proteção: desativado, o celular aceita apps de fora das lojas e comandos pelo cabo USB. Ligue de novo quando terminar de jogar.

**Tocou e não saiu som?** Confira o volume de mídia do celular.

Essa autorização é ampla: ela permite controlar o celular como um cabo ligado a um computador permitiria. O valkey-luz só a usa para tocar na tela, fotografá-la, saber qual app está aberto, medir a velocidade do jogo, ir para a tela inicial e mostrar a barrinha. O código está em `valkey-luz/src`. Para tirar o acesso, desinstale o app e, na tela da *Depuração por Wi-Fi*, esqueça o dispositivo *valkey-luz*.

No piano *mobile*, o valkey-luz muda o tamanho das teclas para a música caber na tela, e fecha o chat do jogo se ele atrapalhar; o botão *RESET* do jogo desfaz o tamanho. A cada **Tocar**, ele também volta o tom (*Transposition*) para 0. Não mexa no piano durante a música: o app para, avisa e arruma quando você apertar **Tocar** de novo. Com a música tocando, **Parar** e **X** pedem um segundo toque. O **–** minimiza a barrinha: fica só o piano redondo, e tocar nele abre de novo. Se o jogo estiver lento e a música tiver muitas notas, o app avisa e toca menos notas nas partes cheias: quanto mais lento, menos notas. Com o jogo a 30 quadros por segundo ou mais durante a música, toca todas. Para achar e conferir o piano, ele olha a tela ao apertar **Tocar**, quando alguém encosta nela durante a música e, antes de tocar, pouco depois de um toque seu no jogo, para ver se você sentou; as fotos não são guardadas nem enviadas. Ele acha as teclas sozinho. Ler uma página leva alguns minutos e usa bastante memória. Em celular fraco, converta no computador e abra o `.mid` ou o `.ahk` no valkey-luz. Alguns jogos proíbem tocar automático, então confira as regras.

## Usar o programa pronto (Windows)

1. Baixe o **Melodix para PC** pelo link lá em cima.
2. Extraia o zip inteiro. Aparecem duas coisas: o `Melodix.exe` e a pasta `arquivos`. Deixe as duas juntas.
3. Abra o `Melodix.exe`, arraste os prints ou o PDF e clique em **Converter**.
4. Clique em **Abrir no AutoHotkey**, depois no piano do jogo, e aperte `F1`.

O AutoHotkey já vem junto. O script gerado pede permissão de administrador, porque jogos abertos como administrador ignoram scripts comuns.

| Tecla | Ação |
| --- | --- |
| `F1` | Tocar |
| `F2` | Parar |
| `F3` | Pausar ou continuar |
| `Esc` | Sair |

O Melodix abre em uma janela própria. Para encerrar, feche a janela: o AutoHotkey continua aberto. As músicas convertidas ficam em `arquivos\saida`; o botão **Abrir pasta** leva até lá.

### Passo a passo no computador

<img src="tutorial/pc-1.png" width="480" alt="Passo 1: Comece pelo test drive: escolha uma das 4 músicas que já vêm no Melodix.">

<img src="tutorial/pc-2.png" width="480" alt="Passo 2: Clique em Ver no piano para ouvir sem abrir o Roblox.">

<img src="tutorial/pc-3.png" width="480" alt="Passo 3: Clique em Abrir no AutoHotkey, aceite o pedido do Windows, clique no piano do jogo e aperte F1.">

<img src="tutorial/pc-4.png" width="480" alt="Passo 4: Para converter a sua, solte os prints ou o PDF e clique em Converter. Com um MIDI, clique em Converter um arquivo MIDI.">

<img src="tutorial/pc-5.png" width="480" alt="Passo 5: Na aba Histórico, clique na música para usar de novo, no coração para favoritar ou na lixeira para tirar da lista. Em Adicionar arquivos .ahk entram os que você já tem.">

<img src="tutorial/pc-6.png" width="480" alt="Passo 6: Na aba Personalização, escolha um estilo pronto ou troque as cores, o fundo e os efeitos.">

## Achar a música

Ao abrir, o Melodix explica onde conseguir a música: um MIDI no Online Sequencer, uma partitura no MuseScore ou a escrita automática do Songscription. Depois do **Já entendi**, a explicação fica na aba **Achar partituras** (no valkey-luz, **Como usar**). Esses sites não têm ligação com o Melodix, e alguns cobram para baixar.

## Personalização

A aba **Personalização** troca as cores, o efeito de fundo e as imagens de cada parte, com foto ou GIF. O texto se ajusta para continuar legível, e tudo é salvo sozinho no seu aparelho. **Voltar ao padrão** desfaz as mudanças. No valkey-luz, dá para mudar também a barrinha que fica sobre o jogo.

## Converter um MIDI

Clique em **Converter um arquivo MIDI** e escolha um `.mid`, ou solte o arquivo em qualquer lugar da janela. Não usa a leitura de partitura, então fica pronto em segundos e toca na velocidade do arquivo. Se o MIDI tiver outros instrumentos, só a parte do piano é usada.

## Ver no piano

Depois de converter, **Ver no piano** abre um teclado igual ao do jogo tocando a prévia, com as mesmas teclas e tempos do `.ahk`. Dá para pausar, pular pela barra e tocar junto com o mouse ou o teclado. **Voltar** leva de volta para baixar.

## Se der problema

Clique em **Deu problema? Abrir registros**, no fim da tela, e envie o arquivo mais recente. Ele tem a versão do Windows, os ajustes, o nome da música e dos arquivos e os erros, mas não a partitura. Se o programa nem abrir, a pasta é `arquivos\logs`: ela fica escondida, então cole o caminho na barra de endereço do Explorador.

## Rodar pelo código-fonte

1. Instale o [Python 3.11 a 3.15](https://www.python.org/downloads/) e marque *Add to PATH*.
2. Instale o [AutoHotkey v2](https://www.autohotkey.com/) para tocar os scripts.
3. Abra o `INICIAR.bat`. A primeira execução baixa as dependências e os modelos do HOMR.

Para gerar o `Melodix.zip`, abra o `GERAR_EXE.bat`.

Para gerar os APKs, use `valkey-luz\montar.ps1`; com `-App melodix-mobile`, gera o Melodix Mobile. O começo do arquivo diz o que instalar. As telas dos dois vêm de `web/`.

## Opções

- **Ordem:** os arquivos são lidos na ordem da lista.
- **BPM:** vazio segue a partitura, incluindo mudanças (`♩ = 80`), `accel.` e `rit.`, 5% mais lento. Sem marca nenhuma, usa 120. Um BPM digitado vale para a música toda.
- **Páginas lado a lado:** se as colunas saírem erradas, escolha 1, 2 ou 3.
- **88 teclas:** as notas extras usam `Ctrl+tecla`. No navegador, `Ctrl+W` e `Ctrl+T` podem fechar ou abrir abas.

## Limites

Só converte partitura de piano. Se achar nomes de outros instrumentos ao lado das pautas, o programa avisa "Isso não é de piano" e não converte.

A leitura óptica pode errar notas ou ritmo, principalmente em prints ruins. Ouça e confira o resultado.

## Licença

[AGPL-3.0](LICENSE). O Melodix usa o [HOMR](https://github.com/liebharc/homr) e o [PyMuPDF](https://github.com/pymupdf/PyMuPDF), ambos disponíveis sob a AGPL-3.0. Os modelos do HOMR incluídos no `Melodix.zip` e no Melodix Mobile têm licença [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). As imagens do visual padrão (`tema/padrao/fundo` e `tema/padrao/entrada`) pertencem aos seus autores e não fazem parte da licença do código. Se uma delas é sua e você quer que saia, abra uma *Issue*.
