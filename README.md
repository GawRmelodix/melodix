# Melodix

Converte partitura (print `.png`/`.jpg` ou `.pdf`) em um script AutoHotkey v2 que toca a música em pianos virtuais de jogos. A conversão roda no seu computador.

## Qual baixar

Os downloads ficam na página de [*Releases*](https://github.com/GawRmelodix/melodix/releases):

| Para | Baixe | O que faz |
| --- | --- | --- |
| Computador com Windows | `Melodix.zip` | Converte print, PDF e MIDI e toca no jogo |
| Celular Android | `melodix-mobile-….apk` | Lê PDF, print e MIDI no próprio celular e gera o `.mid`. Continua lendo com a tela apagada, e só pede permissão para avisar no fim. Não usa a internet |
| Celular Android | `valkey-luz-….apk` | Toca o `.mid` no piano do jogo pelo celular. Está em teste e precisa da permissão de Acessibilidade |

## Usar no celular

1. Na página de *Releases*, baixe o `melodix-mobile-….apk` e toque em **Instalar**. Se o celular pedir, permita que o navegador ou o gerenciador de arquivos instale apps.
2. Se o Google Play Protect disser *A verificação do app é recomendada*, toque em **Verificar app**. Quando aparecer *Este app parece seguro*, toque em **Instalar**.
3. Abra o Melodix Mobile, leia o aviso do começo e escolha o MIDI, o PDF ou os prints.
4. Toque em **Tocar no piano** para ouvir, ou em **Salvar .mid** para guardar a música.

Funciona do Android 8 para cima, com o *Android System WebView* atualizado. Ler uma página de PDF ou print leva alguns minutos e usa bastante memória: em celular fraco, prefira MIDI ou converta no computador.

Para tocar no jogo do celular existe o valkey-luz, que ainda está em teste. O Android pode bloquear a instalação dele, porque não vem da Play Store e usa Acessibilidade. Alguns jogos proíbem tocar automático, então confira as regras.

Se o Play Protect bloquear um dos apps, não o desligue: abra uma *Issue* neste repositório com o texto do aviso e o modelo do celular.

## Usar o programa pronto (Windows)

1. Baixe o `Melodix.zip` na página de *Releases* deste repositório.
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

## Achar a música

Ao abrir, o Melodix explica onde conseguir a música: um MIDI no Online Sequencer, uma partitura no MuseScore ou a escrita automática do Songscription. Depois do **Já entendi**, a explicação fica na aba **Achar partituras**. Esses sites não têm ligação com o Melodix, e alguns cobram para baixar.

## Personalização

A aba **Personalização** troca as cores, o efeito de fundo e as imagens de cada parte, com foto ou GIF. O texto se ajusta para continuar legível, e tudo é salvo sozinho no seu aparelho. **Voltar ao padrão** desfaz as mudanças.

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
