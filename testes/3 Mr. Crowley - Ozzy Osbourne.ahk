#Requires AutoHotkey v2.0
#SingleInstance Force
#UseHook True

; --- Abre sozinho como ADMINISTRADOR (jogos em modo admin ignoram scripts comuns) ---
if !A_IsAdmin {
    try {
        Run '*RunAs "' A_AhkPath '" /restart "' A_ScriptFullPath '"'
        ExitApp
    }
}

; --- Mostra qualquer erro em vez de falhar em silêncio ---
OnError(ShowErr)
ShowErr(e, mode) {
    global Playing
    Playing := false
    ToolTip
    MsgBox "ERRO no script:`n`n" e.Message "`n`nLinha: " e.Line "`nArquivo: " e.File, "Piano - erro"
    return 1
}

; ============================================================
;  Virtual Piano - Player por NOMES DE NOTAS com DURAÇÃO (AHK v2)  -  versão 8.1 (ANTI-BUG, final corrigido)
;  F1 = Tocar | F2 = Parar | F3 = Pausar/Continuar | F4 = Teste | Esc = Sair
;
;  Cifra gerada de Mr. Crowley - Ozzy Osbourne (~296 s) - motor v8.1 legato (DurFrac 1.0)
;
;  v8.1: o ultimo acorde (3 + X juntos, 1,4 s) era cortado em 80% e o script soltava tudo logo depois,
;   o que parecia travar e acabar. Agora o final soa a duracao escrita e espera 300 ms antes de soltar.
;  v8 (ANTI-BUG) - feito comparando o motor do CLOSER (funciona) com o do INTERSTELLAR v7 (travava):
;   O que o v7 tinha de diferente do CLOSER: notas seguradas por até 15 s (até 12 teclas apertadas juntas, o CLOSER
;   chega a 5), tempo de espera calibrado, prioridade AboveNormal, ajustes de acessibilidade/energia do Windows.
;   Quando o jogo engasga (muitas teclas apertadas = muito áudio), ele congela e depois processa TUDO de uma vez,
;   que é o que parece "o script para e pula tudo". Por isso o v8:
;   - volta ao relógio e à espera do CLOSER (limiar de 18 ms, prioridade High) e deixa os "conserta-Windows" DESLIGADOS
;     (FixSticky, FixThrottle) - ligue um por vez só se precisar;
;   - limita as teclas apertadas AO MESMO TEMPO (MaxHeldKeys) e o tempo de cada nota (MaxHoldMs), como no CLOSER;
;   - nunca aperta dois grupos de notas colados (MinGroupGap): se atrasar, espaça em vez de soltar tudo de uma vez;
;   - confere a agenda (CheckOrder) e escreve no log, a cada 10 s, atraso e teclas seguradas.
;
;  v7 (travadas "com o tempo": tecla parada, congela e volta comendo notas):
;   - Windows: desliga o modo de economia/eficiência para este script (ele pode atrasar o relógio sem avisar),
;     usa prioridade AboveNormal (High + espera ativa pode roubar CPU do jogo) e mede a resolução real do Sleep.
;   - Teclas de Aderência: 5x Shift (usado nos sustenidos) pode abrir a janela do Windows, tirar o foco do jogo
;     e "congelar" tudo. O script desliga esse atalho durante a execução e restaura ao sair.
;   - Log em memória (gravar em disco no meio da música pode travar): só vai para piano_log.txt no fim/F2.
;   - Depois de uma TRAVADA (> MaxLate) o relógio recomeça dali e TODAS as notas são tocadas (antes cortava).
;   - Barra de progresso desligada por padrão (ToolTip pode travar com jogo em tela cheia).
;   - UseSendInput: troca o modo de envio das teclas, se o log mostrar "envio lento".
;
;  v6 (para músicas MUITO densas, tipo "Rush"):
;   - KeyGap ADAPTATIVO: se o acorde não cabe até o próximo grupo, o script aperta o espaço entre as
;     teclas (até MinKeyGap) em vez de jogar nota fora. Só corta nota se nem assim couber.
;   - LateSkip: se o script já está atrasado, o acorde seguinte sai só com as notas principais
;     (a mais aguda e a mais grave) em vez de empilhar atraso.
;   - StartAtSec: começa de um ponto da música (para testar só um trecho). ShowProgress: tempo na tela.
;   - MaxHoldMs: nenhuma tecla fica presa mais que isso. Soltar tudo ao fechar o script.
;   - O log mostra o custo médio de cada tecla enviada (compare com SendCost e ajuste ao seu PC/jogo).
;
;  v5: limite de densidade (MaxChord, MaxKeysPerSec) e MinSameKeyGap, para músicas muito cheias.
;
;  v4 (notas "aceleradas"): as pausas curtas (entre as teclas de um acorde) usavam Sleep, que no Windows
;   pode dormir ~15 ms em vez de 8. Um acorde de 5 notas passava de 90 ms, o script atrasava e depois
;   soltava as notas seguintes coladas ("aceleradas"). Agora toda espera curta é de PRECISÃO (relógio de
;   alta resolução), e o acorde é centralizado na batida (começa um pouco antes, ver CenterChords).
;   Os tempos da cifra seguem o JSON (relativos à primeira nota).
;
;  O QUE MUDOU na v3 (motivo de faltar nota na anterior):
;   - Cada nota agora é SEGURADA pelo tempo real do MIDI e solta na hora certa (antes eram só 70 ms
;     para todas, então o baixo e as notas longas sumiam).
;   - Relógio de alta precisão (QueryPerformanceCounter) e agenda ABSOLUTA: cada tecla é apertada/solta
;     no instante exato; nada é "engolido" ou adiado por limite de teclas.
;   - Tempo igual ao do MIDI (TimeScale 1.0). Acordes saem quase juntos (KeyGap ms entre teclas).
;
;  Sintaxe da cifra:
;    A2/300      = nota A2 segurada por 300 ms        G#4  = sustenido (Shift + tecla)
;    [A2/640E5/160] = acorde; cada nota com a sua duração (ms)
;    ~308        = espera até o PRÓXIMO grupo de notas, em ms (tempo exato do arquivo)
;    linha "!pause texto" = pausa até apertar F3
; ============================================================

TimeScale    := 1.0    ; 1.0 = velocidade original do MIDI | 1.2 = 20% mais lento
UseDuration  := true   ; true = segura cada nota pela duração do MIDI | false = toque curto (HoldMs)
DurFrac      := 1.0    ; fração da duração: 1.0 = igual ao MIDI | 0.8 = notas um pouco mais curtas
HoldMs       := 70     ; (só se UseDuration := false) tempo que cada tecla fica apertada
MinHold      := 40     ; nenhuma nota fica menos que isso apertada (o jogo precisa "ver" a tecla)
RetriggerGap := 40     ; mínimo entre SOLTAR uma tecla e apertar a MESMA de novo
KeyGap       := 8      ; ms entre as teclas de um acorde (se o jogo "comer" notas do acorde: tente 8 a 12)
ShiftGap     := 8      ; atraso ao redor do Shift (sustenidos)
MaxLate      := 100    ; se travar mais que isso (ms): o relógio recomeça dali e TODAS as notas são tocadas
MinKeyGap    := 1      ; menor espaço entre as teclas de um acorde quando o tempo aperta (ms)
SendCost     := 1.5    ; custo estimado de cada tecla enviada (ms) - o log mostra o valor real medido
LateSkip     := 0      ; atrasado mais que isso (ms): o acorde sai só com as notas principais | 0 = nunca corta
MaxHoldMs    := 4000   ; nenhuma tecla fica apertada mais que isso (ms)
StartAtSec   := 0      ; começa a tocar deste ponto da música (segundos), para testar um trecho
ShowProgress := false  ; mostra o tempo na tela enquanto toca (ToolTip pode travar com jogo em tela cheia)
Prio         := "High"   ; prioridade do script (igual ao CLOSER, que funciona)
UseSendInput := false  ; true = envia as teclas com SendInput (teste se o log mostrar "envio lento" ou custo alto)
StallLog     := 40     ; registra no log todo envio de acorde mais lento que isso (ms)
FixSticky    := false  ; true = desliga o atalho de Teclas de Aderência enquanto toca (5x Shift abre uma janela do Windows)
FixThrottle  := false  ; true = pede ao Windows para não "economizar" este script
MaxHeldKeys  := 20     ; no máximo N teclas apertadas AO MESMO TEMPO: acima disso solta as mais antigas | 0 = sem limite
MinGroupGap  := 25     ; nunca aperta dois grupos de notas com menos que isso (ms) de intervalo real | 0 = desligado
MaxKeysPerSec := 0   ; limite de teclas por segundo (janela de 1 s) | 0 = sem limite | se o jogo comer nota: 20-25
MaxChord     := 0     ; máximo de teclas por acorde | 0 = sem limite
MinSameKeyGap := 0    ; a MESMA tecla repetida em menos que isso (ms) é pulada | 0 = toca todas
CenterChords := false  ; true = o acorde começa um pouco ANTES, para o meio dele cair na batida
Countdown    := 3      ; segundos de espera ao apertar F1 (para focar o jogo)
DebugLog     := true   ; grava piano_log.txt (atrasos)

Playing := false
Paused  := false
Held    := Map()       ; teclas físicas apertadas agora
LogBuf  := ""          ; log em memória (vai para o disco só no fim)
SleepRes := 1.0        ; resolução real do Sleep (medida ao tocar)
SavedAccess := []      ; configurações de acessibilidade originais (restauradas ao sair)

Sheet := "
(
[D3/1811A3/1811D4/1811F4/1811]~849E3/226~283F3/453~566G3/453~566
[A2/1811E3/1811A3/1811C4/1811E4/1811]~849E3/226~283A2/453~566A3/226~283G3/226~283
[F2/1811C3/1811F3/1811A3/1811C4/1811F4/1811]~849G3/226~283A3/453~566B3/453~566[C3/1811G3/1811C4/1811E4/1811G4/1811]~849
G3/226~284C3/453~566C4/226~283B3/226~283
[A2/1811E3/1811A3/1811C4/1811E4/1811A4/1811]~849B3/226~283C4/453~566D4/453~566
[E3/1811B3/1811E4/1811G4/1811B4/1811]~566B3/453~566E3/906~1132
[A2/906A3/906C4/906]~1132[A#2/453A#3/453D4/453]~566[F2/453F3/453C4/453F4/453]~566
[G2/453G3/453D4/453G4/453]~566[F2/453F3/453C4/453F4/453]~566[E2/453E3/453B3/453E4/453]~566[F2/453F3/453C4/453F4/453]~566
[A2/1811A3/1811D4/1811F4/1811A4/1811]~2264
[C#4/1811E4/1811]~1698F3/226~283E3/226~283
[D3/1811A3/1811D4/1811F4/1811]~850E3/226~283F3/453~566G3/453~566
[A2/1811E3/1811A3/1811C4/1811E4/1811]~849E3/226~283A2/453~566A3/226~283G3/226~283
[F2/1811C3/1811F3/1811A3/1811C4/1811F4/1811]~849G3/226~283A3/453~566B3/453~566
[C3/1811G3/1811C4/1811E4/1811G4/1811]~849G3/226~283C3/453~566C4/226~283B3/226~283
[A2/1811E3/1811A3/1811C4/1811E4/1811A4/1811]~849B3/226~283C4/453~566D4/453~566[E3/1811B3/1811E4/1811G4/1811B4/1811]~566
B3/453~566E3/906~1132
[A2/906A3/906C4/906]~1132[A#2/453A#3/453D4/453]~566[F2/453C3/453F3/453C4/453F4/453]~567
[G2/453D3/453G3/453D4/453G4/453]~566[F2/453C3/453F3/453C4/453F4/453]~566[E2/453B2/453E3/453B3/453E4/453]~566[F2/453C3/453F3/453C4/453F4/453]~566
[A2/1811A3/1811D4/1811F4/1811A4/1811]~3396
F4/453~566E4/226~283E4/226~283
[D2/906D3/1811A3/1811D4/1811F4/1811A4/1811]~283D4/226~1226A2/302~378F2/302~377
[D2/1358D3/1811A3/1811D4/1811F4/1358A4/1358]~283D4/226~566E4/226~283F4/302~378E4/302~188[D3/453A3/453D4/453F4/453A4/453]~189F4/302~377[A#2/453F3/453A#3/453D4/453F4/453]~283
A#3/226~566[A#2/226F3/226A#3/226D4/226F4/226]~849A#2/114~142[C2/114C3/114]~141A#2/114~142A2/114~141
[A#2/453F3/453A#3/453D4/453F4/453]~566F4/453~283[A#2/226F3/226A#3/226D4/226F4/226]~283E4/453~567[C2/453C3/453F4/226]~283E4/226~283
[D2/906D3/1811A3/1811D4/1811F4/1811A4/1811]~283D4/226~1226A2/302~377F2/302~378
[D2/1358D3/1811A3/1811D4/1811F4/1358A4/1358]~283D4/226~566E4/226~283F4/302~377E4/302~189[D3/453A3/453D4/453F4/453A4/453]~188F4/302~378[A#2/453F3/453A#3/453D4/453F4/453]~283
A#3/226~566[A#2/226F3/226A#3/226D4/226F4/226]~849A#2/114~141[C2/114C3/114]~142A#2/114~141A2/114~142
[A#2/453F3/453A#3/453D4/453F4/453]~566A2/226~283[A#2/226F3/226A#3/226D4/226F4/226]~849C2/453~283[A#2/226C3/226F3/226G3/226A#3/226D4/226F4/226]~283[C2/453C3/453G3/453C4/453E4/453G4/453]~142
G4/340~424[A2/226F3/226A#3/226F4/226]~283[C2/226C3/226G3/226C4/226E4/226G4/226]~283C2/453~283G4/114~142F4/114~141[A2/226F3/226A#3/226]~283[C2/226C3/226G3/226C4/226E4/226G4/226]~283[C2/453C3/453G3/453C4/453E4/453G4/453]~283
C4/226~283A2/114~142A#2/114~141[C2/226C3/226D3/114G3/226C4/226E4/226G4/226]~142E3/114~141[C2/453C3/453G3/453C4/453E4/453G4/453]~283C4/226~283[C3/453G3/453A3/226C4/453D4/226E4/453F4/226G4/453]~283[G3/226E4/226F4/226]~283[D2/453D3/906A3/906D4/906F4/906A4/453]~283
F4/226~283F4/226~283[D2/226D3/226A3/226D4/226F4/226A4/226]~284[D2/453D3/906A3/906D4/906F4/906A4/906]~849D3/226~283[D2/453G3/114]~141
A3/114~142[C4/226E4/226]~283[D4/226F4/226]~283[D2/226C4/170E4/170]~212[D4/57F4/57]~71[D2/453E4/396G4/396]~495[E4/57G4/57]~71[D4/453F4/453]~283F4/226~283[C2/453C3/453G3/453C4/453E4/453G4/453]~283
G4/226~283[A2/226F4/226]~283[C2/226C3/226G3/226C4/226E4/226G4/226]~283C2/453~283G4/114~141F4/114~142A2/226~283[C3/226G3/226C4/226E4/226G4/226]~283[C2/453C3/453G3/453C4/453E4/453G4/453]~283
C4/226~283A2/114~141A#2/114~142[C2/226A2/114C3/226G3/226C4/226E4/226G4/226]~141A#2/114~142[C2/453C3/453G3/453C4/453E4/453G4/453]~283D4/226~283[C3/453G3/453C4/453E4/453G4/453]~283[C2/226F4/226]~283[A#2/679F3/453A#3/453D4/453F4/453]~283
F4/226~283[A#2/906F3/906A#3/906F4/453]~283[A#2/226F3/226A#3/226D4/226F4/226]~283[A#2/679F3/453A#3/453D4/453F4/453]~283E4/226~283[A#2/453F3/453A#3/453D4/453F4/453]~283[A#2/226F3/226E4/226]~283[A2/1811E3/906A3/906C#4/906E4/906A4/906]~1132
F4/453~566E4/226~283E4/226~283[D2/906D3/1811A3/1811D4/1811F4/1811A4/1811]~283
D4/226~1227A2/302~377F2/302~377[D2/1358D3/1358A3/1358D4/1358F4/1358A4/1358]~378
D4/302~377E4/302~378[F#3/906F4/302]~377E4/302~189[D3/453A3/453D4/453F4/453A4/453]~188F4/302~378[A#2/453F3/453A#3/453D4/453F4/453]~283
A#3/226~566[A#2/226F3/226A#3/226D4/226F4/226]~849A#2/114~141[C2/114C3/114]~142A#2/114~141A2/114~142[A#2/453F3/453A#3/453D4/453F4/453]~566
F4/453~283[A#2/226F3/226A#3/226D4/226F4/226]~283E4/453~566[C2/453C3/453F4/226]~283E4/226~283[D2/906D3/1811A3/1811D4/1811F4/1811A4/1811]~283
D4/226~1226A2/302~378F2/302~377[D2/1358D3/1358A3/1358D4/1358F4/1358A4/1358]~283
D4/226~566E4/226~283[A#3/906F4/302]~377E4/302~189[D3/453A3/453D4/453F4/453A4/453]~189F4/302~377[A#2/453F3/453A#3/453D4/453F4/453]~283
A#3/226~566[A#2/226F3/226A#3/226D4/226F4/226]~849A#2/114~142[C2/114C3/114]~141A#2/114~142A2/114~141[A#2/453F3/453A#3/453D4/453F4/453]~566
A2/226~283[A#2/226F3/226A#3/226D4/226F4/226]~849C2/453~283[A#2/226C3/226F3/226G3/226A#3/226D4/226F4/226]~284[C2/453C3/453G3/453C4/453E4/453G4/453]~283
G4/226~283[A2/226F3/226A#3/226F4/226]~283[C2/226C3/226G3/226C4/226E4/226G4/226]~283C2/453~283G4/226~283[A2/226F3/226A#3/226F4/226]~283[C2/226C3/226G3/226C4/226E4/226G4/226]~283[C2/453C3/453G3/453C4/453E4/453G4/453]~283
C4/226~283A2/114~141A#2/114~142[C2/226C3/226D3/114G3/226C4/226E4/226G4/226]~141E3/114~142[C2/453C3/453G3/453C4/453E4/453G4/453]~283D4/226~283[C3/453G3/453A3/226C4/453E4/453F4/226G4/453]~283[G3/226E4/226F4/226]~283[D2/453D3/906A3/906D4/906F4/906A4/453]~283
F4/226~283F4/226~283[D2/226D3/226A3/226D4/226F4/226A4/226]~283[D2/453D3/906A3/906D4/906F4/906A4/906]~849D3/226~283[D2/453G3/114]~141
A3/114~142[C4/226E4/226]~283[D4/226F4/226]~283[D2/226C4/170E4/170]~212[D4/57F4/57]~71[D2/453E4/396G4/396]~495[E4/57G4/57]~71[D4/453E4/226F4/453]~283F4/226~283[C2/453C3/453G3/453C4/453E4/453G4/453]~283
G4/226~283[A2/226F4/226]~283[C2/226C3/226G3/226C4/226E4/226G4/226]~283C2/453~283G4/226~283[A2/226F4/226]~283[C3/226G3/226C4/226E4/226G4/226]~283[C2/453C3/453G3/453C4/453E4/453G4/453]~283
C4/226~283A2/114~142A#2/114~141[C2/226A2/114C3/226G3/226C4/226E4/226G4/226]~142A#2/114~141[C2/453C3/453G3/453C4/453E4/453G4/453]~566[C3/453G3/453C4/453D4/226E4/453G4/453]~283[C2/226F4/226]~283[A#2/679F3/453A#3/453D4/453F4/453]~283
F4/226~283[A#2/906F3/906A#3/906F4/453]~283[A#2/226F3/226A#3/226D4/226F4/226]~283[A#2/679F3/453A#3/453D4/453F4/453G4/226]~283F4/226~284[A#2/453F3/453A#3/453D4/453F4/453G4/226]~283[A#2/226F3/226A4/226]~283[A2/1358E3/906A3/906C#4/906E4/906A4/906]~1132
F3/906~1132[D2/1358D3/1358A3/1358D4/1358F4/1358G4/75A4/1358]~94
A4/75~94D5/75~95C5/75~94A4/75~94G4/75~189A4/75~94D5/75~95C5/75~94A4/75~94G4/75~189A4/75~94D5/75~95C5/75~94A4/75~94G4/75~95[D2/453D3/453A3/453D4/453F4/453A4/453]~94A4/75~94D5/75~95C5/75~94A4/75~95D5/75~94[A#2/1358F3/1358A#3/1358D4/1358F4/1358F5/75]~94
D5/75~95C5/75~94D5/75~94C5/75~95A4/75~94C5/75~94A4/75~95G4/75~94A4/75~94G4/75~95F4/75~94G4/75~94F4/75~95D4/75~94F4/75~94D4/75~95C4/75~94[A#2/453F3/453A#3/453D4/453F4/453]~94C4/75~95D4/75~94F4/75~94F4/75~95G4/75~94[C2/1358C3/1358G3/1358C4/1358D4/75E4/1358G4/1358]~94
C4/75~95D4/75~94F4/75~94F4/75~95F4/75~94A4/75~94A4/75~95G4/75~94B4/75~94A4/75~95B4/75~94D5/75~94F5/75~95G#5/75~94G#5/75~94G5/75~95F5/75~94[C2/453C3/453G3/453C4/453E4/453G4/453A#5/75]~94A5/75~95G5/75~94C6/75~94A#5/75~95A5/75~94[D2/1358D3/1358A3/1358D4/1358F4/1358A4/1358C6/453]~849
C6/226~849[C2/453D3/453A3/453D4/453F4/453A4/453]~283C6/75~95A5/75~94C6/75~94[A#2/1358F3/1358A#3/1358D4/1358F4/1358A5/75]~95
A#5/75~94A5/75~94G5/75~95E5/75~94G5/75~94E5/75~95F5/75~94E5/75~94G5/75~189B3/75~94A#5/75~95A5/75~94G5/75~94A5/75~95G5/75~94F5/75~94[A#2/453F3/453A#3/453D4/453F4/453E5/75]~95D5/75~94E5/75~94D5/75~95C5/75~94D5/75~94[E2/1358E3/1358A#3/1358D4/1358G4/1358A4/75B4/1358]~95
C5/75~94A#4/75~94G4/75~95F4/75~94G4/75~94E4/57~71D4/57~71E4/340~991[E2/453D3/226E3/453A#3/453D4/453G4/453B4/453]~283G3/114~141B3/114~142[A2/1811E3/1811A3/1811C#4/1811E4/1811A4/1811C6/453]~566
C6/226~283A#5/75~94C6/75~94A5/75~95A#5/75~94G5/75~94A5/75~95F5/75~94G5/75~94E5/75~95[A2/453F5/75]~94D5/75~94C5/75~95D5/75~94E5/75~94F5/75~95[A2/1358G5/679]~849
C6/453~566G5/679~283A2/453~566[D2/1358D3/1358A3/1358D4/1358F4/1358A4/1358F5/75]~94
D5/75~95C5/75~94D5/75~94C5/75~95A4/75~94F5/75~94D5/75~95C5/75~94D5/75~94C5/75~95A4/75~94F5/75~94D5/75~95D5/75~94D5/75~94C5/75~95A4/75~94[C2/453D3/453A3/453D4/453F4/453A4/453F5/75]~94D5/75~95D5/75~94D5/75~94C5/75~95A4/75~94[A#2/1358F3/1358A#3/1358D4/1358F4/1358F5/75]~94
D5/75~95C5/75~94D5/75~94C5/75~95A4/75~94F5/75~94D5/75~95C5/75~94D5/75~94C5/75~95A4/75~94F5/75~94D5/75~95C5/75~94D5/75~94C5/75~95A4/75~94[A#2/453F3/453A#3/453D4/453F4/453F5/75]~94D5/75~95C5/75~94D5/75~94C5/75~95A4/75~94[C2/1358C3/1358G3/1358C4/1358E4/1358G4/1358]~95
A4/75~94G4/75~94E4/75~95F4/75~94E4/75~94D4/75~189D#4/75~94D4/75~95C#4/75~94D4/75~94E4/114~142F4/57~71E4/57~70D#4/226~283[C2/453C3/453G3/453C4/453E4/453G4/453]~95A4/75~94A#4/75~94A4/75~95G4/75~94A4/75~94[D2/1358D3/1358A3/1358D4/1358F4/1358G4/453A4/1358]~1132
G5/453~566[C2/453D3/453A3/453D4/453F4/453A4/453G5/340]~566[A#2/1358F3/1358A#3/1358D4/1358F4/1358]~142
D4/340~425D4/226~283D4/114~141C4/114~142F4/114~141E4/114~142D4/114~141C4/114~142[A#2/453F3/453A#3/453D4/453F4/453]~141A3/114~142G3/114~141F3/114~142[E2/1358E3/1358G3/114A#3/1358D4/1358G4/1358B4/1358]~141
F3/114~142E3/114~141D3/114~142E3/114~141F3/114~142G3/114~141F3/114~142E3/453~566[E2/453D3/453E3/453A#3/453D4/453G4/453B4/453]~566[A2/1811C#3/453E3/1811A3/1811C#4/1811E4/1811A4/1811]~566
D3/453~566E3/453~566[A#2/453A3/75]~94A#3/75~95A3/75~94A#3/75~94A3/75~189A2/1811~566
G2/453~566[F2/453F4/453]~566[E2/453E4/226]~283E4/226~283[D2/906D3/1811A3/1811D4/1811F4/1811A4/1811]~283
D4/226~1226A2/302~378F2/302~377[D2/1358D3/1358A3/1358D4/1358F4/1358A4/1358]~283
D4/226~566E4/226~283[F#3/906F4/302]~378E4/302~188[D3/453A3/453D4/453F4/453A4/453]~189F4/302~377[A#2/453F3/453A#3/453D4/453F4/453]~283
A#3/226~566[A#2/226F3/226A#3/226D4/226F4/226]~849A#2/114~142[C2/114C3/114]~141A#2/114~142A2/114~142[A#2/453F3/453A#3/453D4/453F4/453]~849
[A#2/226F3/226A#3/226D4/226F4/226]~283E4/453~566[C2/453C3/453F4/226]~283E4/226~283[D2/906D3/1811A3/1811D4/1811F4/1811A4/1811]~283
D4/226~1226A2/302~377F2/302~378[D2/1358D3/1358A3/1358D4/1358F4/1358A4/1358]~283
D4/226~566E4/226~283[A#3/906F4/302]~377E4/302~189[D3/453A3/453D4/453F4/453A4/453]~189F4/302~377[A#2/453F3/453A#3/453D4/453F4/453]~283
A#3/226~566[A#2/226F3/226A#3/226D4/226F4/226]~849A#2/114~142[C2/114C3/114]~141A#2/114~142A2/114~141[A#2/453F3/453A#3/453D4/453F4/453]~566
A2/226~283[A#2/226F3/226A#3/226D4/226F4/226]~849C2/453~283[A#2/226C3/226F3/226G3/226A#3/226D4/226F4/226]~283[C2/453C3/453G3/453C4/453E4/453G4/453]~142
G4/340~424[A2/226F3/226A#3/226F4/226]~283[C2/226C3/226G3/226C4/226E4/226G4/226]~283C2/453~283G4/114~142F4/114~141[A2/226F3/226A#3/226]~283[C2/226C3/226G3/226C4/226E4/226G4/226]~283[C2/453C3/453G3/453C4/453E4/453G4/453]~283
C4/226~283A2/114~142A#2/114~141[C2/226C3/226D3/114G3/226C4/226E4/226G4/226]~142E3/114~141[C2/453C3/453G3/453C4/453E4/453G4/453]~567[C3/453G3/453A3/226C4/453E4/453F4/226G4/453]~283[G3/226D4/226E4/226]~283[D2/453D3/906A3/906D4/906F4/906A4/453]~283
F4/226~283F4/226~283[D2/226D3/226A3/226D4/226F4/226A4/226]~283[D2/453D3/906A3/906D4/906F4/906A4/906]~849D3/226~283[D2/453D3/114]~141
E3/114~142F3/114~141G3/114~142A3/114~141G3/114~142[D2/226F3/114]~141G3/114~142[D2/453A3/114]~141A#3/114~142C4/114~141D4/114~283[F4/340G4/114]~142A4/114~141A#4/114~142[C2/453C3/453G3/453C4/453E4/453G4/453]~283
G4/226~283[A2/226F4/226]~283[C2/226C3/226G3/226C4/226E4/226G4/226]~283C2/453~283G4/226~283[A2/226F4/226]~283[C3/226G3/226C4/226E4/226G4/226]~283[C2/453C3/453G3/453C4/453E4/453G4/453]~283
C4/226~283A2/114~142A#2/114~141[C2/226A2/114C3/226G3/226C4/226E4/226G4/226]~142A#2/114~141[C2/453C3/453G3/453C4/453E4/453G4/453]~566[C3/453G3/453C4/453E4/453G4/453]~283C2/226~283[A#2/679F3/453A#3/453D4/453F4/453]~283
F4/226~283[A#2/906F3/906A#3/906F4/226]~283[A#2/226F3/226A#3/226D4/226F4/226]~283[A#2/679F3/453A#3/453D4/453F4/453G4/226]~283F4/226~283[A#2/453F3/453A#3/453D4/453F4/453G4/226]~283[A#2/226F3/226A4/226]~283[A2/1358E3/906A3/906C#4/906E4/906A4/906]~1132
F3/906~1132[D2/1358D3/1811A3/1811D4/1811F4/1811A4/1811]~708
A3/114~141D4/114~142A3/114~142F4/226~283E4/226~283[C2/453D4/226]~283C4/226~283[A#2/1811F3/1811A#3/1811D4/1811F4/1811]~849
[F4/226A4/226]~283[E4/453G4/453]~566[A#2/453E4/453]~566[C2/1358C3/1811G3/1811C4/1811E4/1811G4/1811]~707
G3/114~142C4/114~141D4/114~142E4/226~283D4/226~283[C2/453C4/226]~283A#3/226~283[D2/1358D3/1811A3/1811D4/1811F4/1811A4/1811]~849
G4/226~283F4/453~566[C2/453D4/226]~283A3/226~283[A#2/1811F3/1811A#3/1811D4/1811F4/1811]~849
[A#3/114D4/114]~142[C4/114D#4/114]~141[D4/226F4/226]~283[C4/226D#4/226]~283[A#2/453A#3/226D4/226]~283A#3/114~142F3/114~141[E2/1358E3/1811G3/453A#3/453B3/1811D4/1811E4/453G4/1811B4/1811]~849
[A#3/226F4/226]~283E4/906~566E2/453~566[A2/1811E3/1811A3/1811C#4/1811E4/1811A4/1811]~566
D4/453~566E4/453~566[A2/453F4/453]~566[A2/1358E4/453]~567
D4/453~566C#4/906~566A2/453~566[D2/1358A2/453D3/1811A3/1811D4/1811F4/1811A4/1811]~849
D4/114~141E4/114~142F4/226~283E4/226~283[C2/453D4/226]~283C4/226~283[A#2/1811F3/1811A#3/1811D4/1811F4/1811]~283
A4/226~283A4/226~283[F4/226A4/226]~283[E4/396G4/396A4/226]~283G4/226~212C3/57~71[A#2/453D3/226G4/226]~283[D3/114E4/226]~141E3/114~142[C2/1358C3/1811G3/1811C4/1811E4/1811G4/1811]~849
E4/114~141F4/114~142G4/226~283F4/226~283[C2/453E4/226]~283[G3/226C4/226E4/226]~283[D2/1358D3/1811A3/1811D4/1811F4/1811A4/1811]~283
F4/226~283F4/226~283[F4/226G4/226]~283[F4/453G4/226]~283A4/226~283[C2/453A3/453D4/453G4/226]~283F4/226~283[A#2/1811F3/1811A#3/1811D4/1811F4/1811]~708
A#3/114~141[A#3/114D4/114]~142[C4/114D#4/114]~141[D4/226F4/226]~283[C4/226D#4/226]~283[A#2/453A#3/226D4/226]~283[D3/226A#3/226]~283[E2/1358E3/1811G3/453A#3/453B3/1811D4/1811E4/453G4/1811B4/1811]~283
E4/226~283E4/226~283[E4/226G4/226]~283E4/906~566E2/453~567[A2/1811E3/1811A3/1811C#4/1811E4/1811A4/1811]~283
E4/226~283E4/226~283[A2/226E4/226]~283[A2/679E4/226]~283E4/226~283E4/226~283A4/226~283A2/1358~1132
A4/906~1132[D2/1811D3/1358A3/1358D4/1358F4/1358A4/1358A5/75]~94
F5/75~94D5/75~95A5/75~94F5/75~94D5/75~95A5/75~94F5/75~95D5/75~94A5/75~94F5/75~95D5/75~94A5/75~94F5/75~95D5/75~94A5/75~94F5/75~95D5/75~94[D3/453A3/453D4/453F4/453A4/453A5/75]~94F5/75~95D5/75~94A5/75~94F5/75~95D5/75~94[G2/1811D3/1358F3/1358A#3/1358D4/1358G4/1358A#5/75]~94
F5/75~95D5/75~94A#5/75~94F5/75~95D5/75~94A#5/75~94F5/75~95D5/75~94A#5/75~94F5/75~95D5/75~94A#5/75~94F5/75~95D5/75~94A#5/75~94F5/75~95D5/75~94[G2/453D3/453F3/453A#3/453D4/453G4/453A#5/75]~94F5/75~95D5/75~94A#5/75~94F5/75~95D5/75~94[C2/1811C3/1358G3/1358C4/1358E4/1358G4/1358G5/75]~94
E5/75~95C5/75~94G5/75~94E5/75~95C5/75~94G5/75~94E5/75~95C5/75~94G5/75~94E5/75~95C5/75~94G5/75~95E5/75~94C5/75~94G5/75~95E5/75~94C5/75~94[C3/453G3/453C4/453E4/453G4/453G5/75]~95E5/75~94C5/75~94G5/75~95E5/75~94C5/75~94[F2/1811C3/1358F3/1358A3/1358C4/1358F4/1358A5/75]~95
F5/75~94C5/75~94A5/75~95F5/75~94C5/75~94A5/75~95F5/75~94C5/75~94A5/75~95F5/75~94C5/75~94A5/75~95F5/75~94C5/75~94A5/75~95F5/75~94C5/75~94[F2/453C3/453F3/453A3/453C4/453F4/453A5/75]~95F5/75~94C5/75~94A5/75~95F5/75~94C5/75~94[A#2/1811F3/1358A#3/1358D4/1358F4/1358A#4/114D5/114]~142
[C5/114D#5/114]~141[A#4/114D5/114]~142[C5/114D#5/114]~141[A#4/114D5/114]~142[C5/114D#5/114]~141[A#4/114D5/114]~142[C5/57D#5/57]~71[C5/57D#5/57]~70[D5/226F5/226]~283[C5/226D#5/226]~284[A#2/453F3/453A#3/453D4/453F4/453A#4/226D5/226]~283[C5/226D#5/226]~283[E2/1811B2/1358D3/1358G3/1358B3/1358E4/1358G5/57]~70
G5/57~71G5/57~71G5/57~71G5/57~70G5/57~71G5/57~71G5/57~71E5/57~70E5/57~71E5/57~71E5/57~71E5/57~70E5/57~71E5/57~71E5/57~71A#4/57~70A#4/57~71A#4/57~71A#4/57~71A#4/57~70A#4/57~71A#4/57~71A#4/57~71[E2/453B2/453D3/453G3/453B3/453E4/453E5/57]~70E5/57~71E5/57~71E5/57~71E5/57~70E5/57~71E5/57~71E5/57~71[A2/1811E3/1811A3/1811C#4/1811E4/1811C#5/57]~70
C#5/57~71C#5/57~71C#5/57~71C#5/57~70C#5/57~71C#5/57~71C#5/57~71D5/57~70D5/57~71D5/57~71D5/57~71D5/57~70D5/57~71D5/57~71D5/57~71E5/57~71E5/57~70E5/57~71E5/57~71E5/57~71E5/57~70E5/57~71E5/57~71F5/57~71F5/57~70F5/57~71F5/57~71[A2/226F5/57]~71F5/57~70F5/57~71F5/57~71[A2/2717E3/1358A3/1358C#4/1358E4/1358E5/453]~566
D5/75~94E5/75~95D5/75~94E5/75~94D5/75~95E5/75~94E5/453~566[A2/453E3/453A3/453C#4/453E4/453C#5/453]~566[D2/1811D3/1358A3/1358D4/1358F4/1358A4/1358C#5/75]~94
D5/75~95C#5/75~94D5/75~94C#5/75~95D5/75~94A4/75~94A#4/75~95A4/75~94A#4/75~94A4/75~95A#4/75~94E4/75~94F4/75~95E4/75~94F4/75~94E4/75~95F4/75~94[D3/453A3/453C#4/75D4/453F4/453A4/453]~94D4/75~95C#4/75~94D4/75~94C#4/75~95D4/75~94[G2/1811D3/1358F3/1358A#3/1358D4/1358E4/114G4/1358]~142
F#4/114~141A4/114~142A#4/114~141D5/114~142F5/114~141E5/114~142D5/114~141C5/453~566[G2/453D3/453F3/453A#3/453D4/453G4/453]~283E4/114~142E4/114~141[C2/1811C3/1358G3/1358C4/1358E4/1358G4/1358A4/114]~142
A#4/114~141A4/114~142G4/114~141A4/114~142G4/114~141F4/114~142E4/114~141F4/114~142E4/114~141D4/114~142C4/114~141[C3/453G3/453A#3/114C4/453E4/453G4/453]~142A3/114~141G3/114~142F3/114~141[F2/1811C3/1358F3/1358G3/114A3/1358C4/1358F4/1358]~142
F3/114~141E3/114~142D3/114~141E3/114~142G3/114~141A3/114~142G3/114~142F3/906~566[F2/453C3/453F3/453A3/453C4/453F4/453]~566[F2/75A#2/1811F3/1358A#3/1358D4/1358F4/1358]~94
G2/75~94A2/75~95A#2/75~94C3/75~94D3/75~95E3/75~94F3/75~94G3/75~95A3/75~94A#3/75~94C4/75~95A#3/75~94C4/75~94D4/75~95E4/75~94F4/75~94G4/75~95[A#2/453F3/453A#3/453D4/453F4/453A4/75]~94A#4/75~94C5/75~95A#4/75~94A4/75~94G4/75~95[E2/1811B2/1358D3/1358G3/1358B3/1358E4/1358A4/114]~141
G4/114~142F4/114~141E4/114~142F4/114~141E4/114~142G4/114~141A4/114~142G4/453~566[E2/453B2/453D3/453G3/453B3/453E4/453F4/226]~283E4/226~283[A2/1811E3/1811A3/1811C#4/1811E4/1811]~94
D4/75~95C#4/75~94D4/75~94C#4/75~95D4/75~94E4/90~113D4/90~113E4/90~114D4/90~113E4/90~113F4/90~113E4/90~113F4/90~114E4/90~113F4/90~113G4/75~94F4/75~95G4/75~94F4/75~94G4/75~95F4/75~94[A2/1811E3/1358A3/1358C#4/1358E4/1358A4/75]~94
G4/75~95A4/75~94G4/75~94A4/75~95A#4/75~94A4/75~94A#4/75~95A4/75~94A#4/75~94A4/75~95A#4/75~94C5/75~94A#4/75~95C5/75~94A#4/75~94C5/75~95A#4/75~94[A2/453E3/453A3/453C#4/453E4/453D5/75]~94C5/75~95D5/75~94C5/75~94D5/75~95C5/75~94[D2/1358D3/1358A3/1358D4/1358F4/1358A4/1358E5/340]~425
F5/114~141D5/453~1132[D2/453D3/453A3/453D4/453F4/453A4/453E5/226]~283F5/226~283[G2/1358D3/1358F3/1358A#3/1358D4/1358G4/1358E5/340]~425
F5/114~141D5/906~1132[G2/453D3/453F3/453A#3/453D4/453G4/453]~425[G3/40F5/85]~141[C2/1358C3/1358G3/1358C4/1358E4/1358G4/1358A5/114]~142
A#5/114~141A5/114~142G5/114~142A5/114~141G5/114~142F5/114~141E5/114~142F5/114~141G5/114~142A5/114~141G5/114~142[C2/453C3/453G3/453C4/453E4/453G4/453F5/151]~188E5/151~189C6/151~189[F2/1358C3/1358F3/1358A3/1358C4/1358F4/1358C6/453]~566
C6/453~566C6/453~566[F2/453C3/453F3/453A3/453C4/453F4/453A#5/226]~283A5/226~283[A#2/1358F3/1358A#3/1358D4/1358F4/1358C#6/64]~80
B5/64~81A#5/64~81A5/64~81B5/64~80A#5/64~81A5/64~82[G#5/40A5/40]~71B5/57~70A5/57~71G#5/57~71G5/57~71A#5/57~70G#5/57~71G5/57~71[F#5/40A5/57]~106G5/57~71F#5/57~70[F5/40G#5/57]~107F#5/57~70F5/57~71[E5/40G5/40]~71[A#2/453F3/453A#3/453D4/453F4/453F5/57]~106E5/40~177A4/57~71A#4/57~70A4/57~71G4/57~71[E2/1358B2/1358D3/1358G3/1358B3/1358E4/1358A4/114]~141
G4/57~71F4/57~71E4/57~71D4/57~70E4/75~95D4/75~94C4/75~94A#3/114~142A3/114~141G3/114~142A3/114~141G3/114~142E3/114~142F3/114~141[E2/453B2/453D3/453E3/114G3/453B3/453E4/453]~142F3/226~283G3/114~141[A2/1811E3/1811A3/1811C#4/1811E4/1811]~566
G3/453~566F3/453~566E3/453~283A#2/226~283[A2/1811D3/453E3/1358A3/1358C#4/1358E4/1358]~566
C3/453~566A2/453~566[G2/226A2/453E3/453A3/453C#4/453E4/453]~283F2/226~283[D2/1811D3/1358A3/1358D4/1358F4/1358A4/1358]~1415
D3/114~142C3/114~141[D3/453A3/453D4/453F4/453A4/453]~142F3/114~141D3/114~142C3/114~141[G2/1811D3/1358F3/1358A#3/1358D4/1358G4/1358]~1416
G#3/114~141F3/114~142[G2/453D3/453F3/453G3/114A#3/453D4/453G4/453]~141F3/114~142D3/114~141C3/114~142[C2/1811C3/1358D3/453G3/1358C4/1358E4/1358G4/1358]~566
C3/453~566D3/453~566[C3/453F3/226G3/453C4/453E4/453G4/453]~283G3/226~283[F2/1811C3/1358F3/1358G#3/114A3/1358C4/1358F4/1358]~141
A3/114~142C4/114~141D4/114~142F4/114~141E4/114~142D4/114~141C4/114~142D4/906~566[F2/453C3/453F3/453A3/453C4/453F4/453]~566[A#2/1811F3/1358A#3/1358D4/1358F4/1358A4/114]~141
A#4/114~142A4/114~141G4/114~142A4/114~141G4/114~142F4/114~142E4/114~141F4/114~142E4/114~141D4/114~142E4/114~141[A#2/453F3/453A#3/453D4/453F4/453]~142C4/114~141F4/114~142C4/114~141[E2/1358B2/1358D3/1358G3/1358B3/1358D4/114E4/1358]~142
C4/114~141A#3/114~142A3/114~141G3/114~142F3/114~141G3/114~142F3/114~141E3/114~142D3/114~141E3/114~142G3/114~141[E2/453B2/453D3/453G3/453A3/114B3/453E4/453]~142G3/114~141F3/226~283[A2/1811E3/1811A3/1811C#4/1811E4/1811]~566
G3/453~566F3/453~566D3/453~283A#2/226
)"

SetKeyDelay -1, -1
ProcessSetPriority Prio
DllCall("winmm\timeBeginPeriod", "UInt", 1)        ; Sleep com precisão de ~1 ms
OnExit((*) => DllCall("winmm\timeEndPeriod", "UInt", 1))
OnExit((*) => ReleaseAll())                           ; nunca deixa tecla presa ao fechar
OnExit((*) => FlushLog())
OnExit((*) => RestoreAccess())
if FixThrottle
    NoThrottle()                                      ; Windows não pode "economizar" este script
if FixSticky
    NoStickyPopup()                                   ; 5x Shift não abre a janela de Teclas de Aderência

WhiteKeys := "1234567890qwertyuiopasdfghjklzxcvbnm"   ; C2 ... C7 (teclas brancas)

QPF := 1.0
f := 0
DllCall("QueryPerformanceFrequency", "Int64*", &f)
QPF := f / 1000.0                                      ; contagens por milissegundo

; Relógio de alta precisão (ms)
NowMs() {
    global QPF
    c := 0
    DllCall("QueryPerformanceCounter", "Int64*", &c)
    return c / QPF
}

; Mede quanto o Sleep 1 realmente dorme neste PC agora (1-2 ms = ótimo | ~15 ms = Windows com timer lento)
CalibrateSleep() {
    global SleepRes
    t0 := NowMs()
    Loop 8
        Sleep 1
    SleepRes := Min(Max((NowMs() - t0) / 8, 0.5), 20)
}

; Espera curta e EXATA (ms). Dorme enquanto dá e só "gira" nos últimos ms (gasta menos CPU do jogo).
PreciseWait(ms) {
    global SleepRes
    target := NowMs() + ms
    while (target - NowMs() > 0) {
        if (target - NowMs() > 18)
            Sleep 1
        else
            Sleep -1                       ; não dorme, só deixa F2/F3 funcionarem
    }
}

; Impede o modo de economia/eficiência do Windows de atrasar este script (causa comum de travadas com o tempo)
NoThrottle() {
    buf := Buffer(12, 0)
    NumPut("UInt", 1, buf, 0)              ; Version
    NumPut("UInt", 5, buf, 4)              ; ControlMask: EXECUTION_SPEED (1) + IGNORE_TIMER_RESOLUTION (4)
    NumPut("UInt", 0, buf, 8)              ; StateMask 0 = sem economia
    try DllCall("SetProcessInformation", "Ptr", DllCall("GetCurrentProcess", "Ptr"), "Int", 4, "Ptr", buf, "UInt", 12)
}

; Desliga (só enquanto o script roda) os atalhos de Teclas de Aderência / Filtro / Alternância.
; Apertar Shift 5x seguidas abre uma janela do Windows que tira o foco do jogo e congela as teclas.
NoStickyPopup() {
    global SavedAccess
    for spec in [[0x3A, 0x3B, 8], [0x32, 0x33, 24], [0x34, 0x35, 8]] {
        gcode := spec[1]
        scode := spec[2]
        sz := spec[3]
        buf := Buffer(sz, 0)
        NumPut("UInt", sz, buf, 0)
        if !DllCall("SystemParametersInfo", "UInt", gcode, "UInt", sz, "Ptr", buf, "UInt", 0)
            continue
        orig := Buffer(sz, 0)
        DllCall("RtlMoveMemory", "Ptr", orig, "Ptr", buf, "UPtr", sz)
        flags := NumGet(buf, 4, "UInt")
        NumPut("UInt", flags & ~0x4 & ~0x8, buf, 4)    ; sem atalho (HOTKEYACTIVE) e sem confirmação
        DllCall("SystemParametersInfo", "UInt", scode, "UInt", sz, "Ptr", buf, "UInt", 0)
        SavedAccess.Push({scode: scode, sz: sz, buf: orig})
    }
}

RestoreAccess() {
    global SavedAccess
    for it in SavedAccess
        DllCall("SystemParametersInfo", "UInt", it.scode, "UInt", it.sz, "Ptr", it.buf, "UInt", 0)
}

; Log em memória (gravar em disco no meio da música pode travar)
LogMsg(msg) {
    global LogBuf, DebugLog
    if (DebugLog && StrLen(LogBuf) < 300000)
        LogBuf .= msg "`n"
}

FlushLog() {
    global LogBuf, DebugLog
    if (DebugLog && LogBuf != "") {
        try FileAppend LogBuf, A_ScriptDir "\piano_log.txt"
        LogBuf := ""
    }
}

; Envio de tecla (SendEvent ou SendInput, conforme UseSendInput)
Snd(str) {
    global UseSendInput
    if UseSendInput
        SendInput str
    else
        SendEvent str
}

; ---------- Nome da nota -> tecla ----------
; Retorna a tecla ("6", "f"...) ou "+o" (Shift + o) para sustenidos. "" se estiver fora do piano.
NoteToSpec(letter, sharp, oct) {
    global WhiteKeys
    ; 88 teclas: fora de C2..C7 usa Ctrl (A0..B1 = Ctrl+1..t | C#7..C8 = Ctrl+y..j)
    p := 12 * (oct + 1) + [0, 2, 4, 5, 7, 9, 11][InStr("CDEFGAB", letter)] + (sharp ? 1 : 0)
    if (p >= 21 && p < 36)
        return "^" SubStr("1234567890qwert", p - 20, 1)
    if (p > 96 && p <= 108)
        return "^" SubStr("yuiopasdfghj", p - 96, 1)
    idx := (oct - 2) * 7 + (InStr("CDEFGAB", letter) - 1)
    shift := false
    if (sharp) {
        if (letter = "E" || letter = "B")
            idx += 1                      ; E# = F, B# = C da próxima oitava
        else
            shift := true
    }
    if (idx < 0 || idx >= StrLen(WhiteKeys))
        return ""
    k := SubStr(WhiteKeys, idx + 1, 1)
    return shift ? "+" k : k
}

; Tecla "pura" de um spec ("+o" -> "o")
RawKey(spec) {
    return (SubStr(spec, 1, 1) = "+" || SubStr(spec, 1, 1) = "^") ? SubStr(spec, 2) : spec
}

; Lê uma nota (ex: "A2", "G#4", "F#2/640") em str na posição pos.
; &len = tamanho lido (0 se não for nota) | &dur = duração em ms (0 se não informada)
ParseNote(str, pos, &len, &dur) {
    len := 0
    dur := 0
    c := SubStr(str, pos, 1)
    if !(c ~= "^[A-G]$")
        return ""
    p := pos + 1
    sharp := false
    if (SubStr(str, p, 1) = "#") {
        sharp := true
        p++
    }
    d := SubStr(str, p, 1)
    if !(d ~= "^[0-9]$")
        return ""
    p++
    if (SubStr(str, p, 1) = "/") {
        q := p + 1
        num := ""
        while (SubStr(str, q, 1) ~= "^\d$") {
            num .= SubStr(str, q, 1)
            q++
        }
        if (num != "") {
            dur := Integer(num)
            p := q
        }
    }
    len := p - pos
    return NoteToSpec(c, sharp, Integer(d))
}

; ---------- Cifra -> lista de grupos de notas com o instante de cada um ----------
ParseSheet() {
    global Sheet, TimeScale
    onsets := []
    t := 0.0
    for line in StrSplit(Sheet, "`n", "`r") {
        line := Trim(line)
        if (line = "" || SubStr(line, 1, 3) = "***")
            continue
        if (SubStr(line, 1, 6) = "!pause") {
            onsets.Push({t: t, pause: Trim(SubStr(line, 7)), notes: []})
            continue
        }
        i := 1
        n := StrLen(line)
        while (i <= n) {
            c := SubStr(line, i, 1)
            if (c = "~") {                          ; ~ms = espera até o próximo grupo
                j := i + 1
                num := ""
                while (j <= n && SubStr(line, j, 1) ~= "^\d$") {
                    num .= SubStr(line, j, 1)
                    j++
                }
                if (num != "")
                    t += Integer(num) * TimeScale
                i := j
                continue
            }
            notes := []
            if (c = "[") {                          ; acorde
                j := InStr(line, "]", , i)
                if (!j) {
                    i++
                    continue
                }
                inner := SubStr(line, i + 1, j - i - 1)
                p := 1
                while (p <= StrLen(inner)) {
                    s := ParseNote(inner, p, &len, &dur)
                    if (len = 0) {
                        p++
                        continue
                    }
                    if (s != "")
                        notes.Push({spec: s, dur: dur})
                    p += len
                }
                i := j + 1
            } else {                                ; nota solta
                s := ParseNote(line, i, &len, &dur)
                if (len = 0) {
                    i++
                    continue
                }
                if (s != "")
                    notes.Push({spec: s, dur: dur})
                i += len
            }
            if (notes.Length)
                onsets.Push({t: t, pause: "", notes: notes})
        }
    }
    return onsets
}

; Ordena por tempo (soltar antes de apertar no mesmo instante). Insertion sort: a lista já é quase ordenada.
ActBefore(x, y) {
    if (x.t != y.t)
        return x.t < y.t
    return (x.d = 0 && y.d = 1)
}
SortActs(arr) {
    Loop arr.Length - 1 {
        i := A_Index + 1
        x := arr[i]
        j := i - 1
        while (j >= 1 && ActBefore(x, arr[j])) {
            arr[j + 1] := arr[j]
            j--
        }
        arr[j + 1] := x
    }
}

; Altura da nota para ordenar (sustenido fica meio passo acima da tecla branca)
SpecPitch(spec) {
    global WhiteKeys
    if (SubStr(spec, 1, 1) = "^") {      ; Ctrl: graves antes de tudo, agudas depois de tudo
        i := InStr("1234567890qwert", SubStr(spec, 2), true)
        return i ? i - 20 : 100 + InStr("yuiopasdfghj", SubStr(spec, 2), true)
    }
    sh := (SubStr(spec, 1, 1) = "+")
    k := sh ? SubStr(spec, 2) : spec
    return InStr(WhiteKeys, k) + (sh ? 0.5 : 0)
}

; Escolhe no máximo lim notas do grupo: a mais AGUDA (melodia), a mais GRAVE (baixo), depois as mais LONGAS.
; Devolve na ordem original (grave -> agudo).
PickNotes(cand, lim) {
    n := cand.Length
    if (n <= lim)
        return cand
    top := 1
    bot := 1
    Loop n {
        i := A_Index
        if (cand[i].pitch > cand[top].pitch)
            top := i
        if (cand[i].pitch < cand[bot].pitch)
            bot := i
    }
    taken := Map()
    taken[top] := true
    cnt := 1
    if (lim >= 2 && bot != top) {
        taken[bot] := true
        cnt := 2
    }
    while (cnt < lim) {
        best := 0
        Loop n {
            i := A_Index
            if taken.Has(i)
                continue
            if (best = 0 || cand[i].dur > cand[best].dur || (cand[i].dur = cand[best].dur && cand[i].pitch > cand[best].pitch))
                best := i
        }
        if (best = 0)
            break
        taken[best] := true
        cnt += 1
    }
    result := []
    for i, nt in cand {
        if taken.Has(i)
            result.Push(nt)
    }
    return result
}

; ---------- Agenda: cada tecla apertada e solta no instante exato ----------
BuildActions(onsets) {
    global UseDuration, DurFrac, HoldMs, MinHold, RetriggerGap, TimeScale, CenterChords, KeyGap, ShiftGap, MinSameKeyGap, MaxKeysPerSec, MaxChord, MinKeyGap, SendCost, MaxHoldMs
    lastNote := Map()                        ; tecla física -> última nota que a usou
    all := []
    recent := []                             ; teclas tocadas por grupo (para o limite por segundo)
    for oi, o in onsets {
        ; 1) candidatas: tira repetição rápida da mesma tecla e duplicatas do mesmo instante
        seen := Map()
        cand := []
        for nt in o.notes {
            r := RawKey(nt.spec)
            if (MinSameKeyGap > 0 && lastNote.Has(r) && o.t - lastNote[r].t < MinSameKeyGap)
                continue
            if seen.Has(r) {                 ; mesma tecla duas vezes no mesmo instante: vale a mais longa
                if (nt.dur > seen[r].dur)
                    seen[r].dur := nt.dur
                continue
            }
            nt.raw := r
            nt.pitch := SpecPitch(nt.spec)
            seen[r] := nt
            cand.Push(nt)
        }
        ; 2) limites de densidade: tamanho do acorde, tempo até o próximo grupo e teclas por segundo
        lim := (MaxChord > 0) ? MaxChord : 99
        if (oi < onsets.Length) {
            gap := onsets[oi + 1].t - o.t
            lim := Min(lim, Max(1, 1 + Floor((0.7 * gap - 2 * ShiftGap) / (MinKeyGap + SendCost))))
        }
        if (MaxKeysPerSec > 0) {
            used := 0
            k := recent.Length
            while (k >= 1 && recent[k].t > o.t - 1000) {
                used += recent[k].c
                k--
            }
            lim := Min(lim, Max(1, MaxKeysPerSec - used))
        }
        keep := PickNotes(cand, lim)
        recent.Push({t: o.t, c: keep.Length})
        ; espaço entre as teclas deste acorde: o desejado (KeyGap) ou menor, se o tempo até o próximo grupo apertar
        nb := 0
        for nt in keep {
            if (SubStr(nt.spec, 1, 1) = "+")
                nb += 1
        }
        sg := nb ? 2 * ShiftGap : 0
        for nt in keep {
            if (SubStr(nt.spec, 1, 1) = "^") {
                sg += 2 * ShiftGap
                break
            }
        }
        kg := KeyGap
        if (keep.Length > 1 && oi < onsets.Length) {
            room := 0.7 * (onsets[oi + 1].t - o.t) - sg
            if ((keep.Length - 1) * (kg + SendCost) > room)
                kg := Max(MinKeyGap, room / (keep.Length - 1) - SendCost)
        }
        o.kg := kg
        o.cost := (keep.Length > 1 ? (keep.Length - 1) * (kg + SendCost) : 0) + sg
        for nt in keep {
            nt.t := o.t
            nt.next := 1e12
            if lastNote.Has(nt.raw)
                lastNote[nt.raw].next := o.t     ; a nota anterior dessa tecla precisa soltar antes daqui
            lastNote[nt.raw] := nt
            all.Push(nt)
        }
        o.notes := keep
    }
    lastT := onsets[onsets.Length].t         ; o último acorde da música (o final)
    for nt in all {
        if (UseDuration && nt.dur > 0)
            h := nt.dur * TimeScale * DurFrac
        else
            h := HoldMs
        h := Min(Max(h, MinHold), MaxHoldMs)
        if (nt.t >= lastT && nt.next = 1e12) {      ; último acorde: soa a duração inteira escrita, sem corte
            h := (nt.dur > 0) ? nt.dur * TimeScale : h
            h := Max(h, 300)
        }
        off := nt.t + h
        off := Min(off, nt.next - RetriggerGap)
        off := Max(off, nt.t + 20)
        off := Min(off, nt.next - 3)
        nt.off := off
    }
    acts := []
    for o in onsets {
        lead := 0
        if (CenterChords && o.notes.Length > 1)
            lead := Min(o.cost / 2, RetriggerGap - 5)
        acts.Push({t: o.t - lead, d: 1, o: o, k: ""})
        for nt in o.notes
            acts.Push({t: nt.off, d: 0, o: "", k: nt.raw})
    }
    SortActs(acts)
    return acts
}

; ---------- Teclas ----------
DownKey(k) {
    global Held
    if Held.Has(k) {                         ; já estava apertada: solta antes
        Snd "{" k " up}"
        PreciseWait(2)
    }
    Snd "{" k " down}"
    Held[k] := NowMs()                       ; hora em que apertou (para soltar a mais antiga)
}

KeyUp(k) {
    global Held
    if !Held.Has(k)
        return
    Snd "{" k " up}"
    Held.Delete(k)
}

; Solta a tecla apertada há mais tempo
ReleaseOldest() {
    global Held
    oldest := ""
    t0 := 1.0e18
    for k, tm in Held {
        if (tm < t0) {
            t0 := tm
            oldest := k
        }
    }
    if (oldest != "") {
        Snd "{" oldest " up}"
        Held.Delete(oldest)
    }
}

ReleaseAll() {
    global Held
    for k, v in Held
        Snd "{" k " up}"
    Held.Clear()
    Snd "{Shift up}"
    Snd "{Ctrl up}"
}

; Aperta todas as notas de um grupo (acorde). Sustenidos: Shift apertado UMA vez só.
; kg = espaço entre as teclas (ms); se não vier, usa KeyGap.
PressGroup(notes, kg := -1) {
    global KeyGap, ShiftGap, MaxHeldKeys, Held
    if (kg < 0)
        kg := KeyGap
    if (MaxHeldKeys > 0) {                  ; limite de teclas apertadas juntas: solta as mais antigas
        while (Held.Count > 0 && Held.Count + notes.Length > MaxHeldKeys)
            ReleaseOldest()
    }
    blacks := []
    whites := []
    ctrls := []
    for nt in notes {
        if (SubStr(nt.spec, 1, 1) = "^")
            ctrls.Push(nt.raw)
        else if (SubStr(nt.spec, 1, 1) = "+")
            blacks.Push(nt.raw)
        else
            whites.Push(nt.raw)
    }
    if (ctrls.Length) {
        Snd "{Ctrl down}"
        if (ShiftGap > 0)
            PreciseWait(ShiftGap)
        for k in ctrls {
            DownKey(k)
            if (A_Index < ctrls.Length && kg > 0)
                PreciseWait(kg)
        }
        if (ShiftGap > 0)
            PreciseWait(ShiftGap)
        Snd "{Ctrl up}"
        if ((blacks.Length || whites.Length) && kg > 0)
            PreciseWait(kg)
    }
    if (blacks.Length) {
        Snd "{Shift down}"
        if (ShiftGap > 0)
            PreciseWait(ShiftGap)
        for k in blacks {
            DownKey(k)
            if (A_Index < blacks.Length && kg > 0)
                PreciseWait(kg)
        }
        if (ShiftGap > 0)
            PreciseWait(ShiftGap)
        Snd "{Shift up}"
        if (whites.Length && kg > 0)
            PreciseWait(kg)
    }
    for k in whites {
        DownKey(k)
        if (A_Index < whites.Length && kg > 0)
            PreciseWait(kg)
    }
}

; Espera durante a pausa (F3) e devolve quanto tempo ficou parado
WaitWhilePaused() {
    global Paused, Playing
    ReleaseAll()
    t0 := NowMs()
    while (Paused && Playing)
        Sleep 30
    ToolTip
    return NowMs() - t0
}

; Confere se a agenda está em ordem de tempo (nunca deveria falhar); se não, ordena de novo
CheckOrder(acts) {
    Loop acts.Length - 1 {
        if (acts[A_Index + 1].t < acts[A_Index].t) {
            LogMsg("AGENDA FORA DE ORDEM em " Round(acts[A_Index].t) " ms -> ordenada de novo")
            SortActs(acts)
            return
        }
    }
}

FmtTime(ms) {
    sec := Floor(ms / 1000)
    return Format("{:d}:{:02d}", sec // 60, Mod(sec, 60))
}

PlaySong() {
    global Playing, Paused, Countdown, DebugLog, MaxLate, LateSkip, StartAtSec, ShowProgress, StallLog, SleepRes, Held, MinGroupGap
    if Playing
        return
    Playing := true
    Paused := false
    ToolTip "Preparando a música..."
    onsets := ParseSheet()
    acts := BuildActions(onsets)
    CheckOrder(acts)
    total := acts.Length ? acts[acts.Length].t : 0
    ToolTip "Começando em " Countdown "s... clique na janela do piano"
    Sleep Countdown * 1000
    ToolTip
    if DebugLog
        try FileDelete A_ScriptDir "\piano_log.txt"

    startOff := StartAtSec * 1000
    startMs := NowMs() + 100 - startOff
    worst := 0
    nLate := 0
    nSkip := 0
    nRebase := 0
    worstCost := 0
    sumCost := 0
    sumKeys := 0
    nextTip := 0
    nextBeat := 0
    lastPress := 0
    maxHeld := 0

    for act in acts {
        if ((act.d = 1 ? act.o.t : act.t) < startOff)
            continue
        Loop {                                   ; espera até a hora exata da ação
            if !Playing {
                ReleaseAll()
                LogMsg("parado pelo usuário (F2)")
                FlushLog()
                return
            }
            if Paused {
                startMs += WaitWhilePaused()
                continue
            }
            rem := startMs + act.t - NowMs()
            if (rem <= 0)
                break
            if (rem > 18)
                Sleep 1
            else
                Sleep -1
        }
        lat := NowMs() - (startMs + act.t)
        if (act.d = 1) {
            if (lat > worst)
                worst := lat
            if (lat > 15) {
                nLate += 1
                LogMsg("atraso de " Round(lat) " ms em t=" Round(act.t) " ms")
            }
        }
        if (lat > MaxLate) {                     ; congelou: recomeça o relógio dali e toca TUDO (não corta nota)
            LogMsg("TRAVADA de " Round(lat) " ms em t=" Round(act.t) " ms -> relogio reiniciado, nenhuma nota cortada")
            startMs += lat
            lat := 0
            nRebase += 1
        }
        if (act.d = 1) {
            if (act.o.pause != "") {
                Paused := true
                ToolTip "PAUSADO: " act.o.pause
                startMs += WaitWhilePaused()
                continue
            }
            notes := act.o.notes
            if (LateSkip > 0 && lat > LateSkip && notes.Length > 1) {   ; atrasado: só as notas principais
                before := notes.Length
                notes := PickNotes(notes, lat > LateSkip * 2 ? 1 : 2)
                nSkip += before - notes.Length
            }
            gapReal := NowMs() - lastPress           ; anti-rajada: espaça grupos colados em vez de soltar tudo junto
            if (MinGroupGap > 0 && gapReal < MinGroupGap)
                PreciseWait(MinGroupGap - gapReal)
            lastPress := NowMs()
            c0 := NowMs()
            PressGroup(notes, act.o.kg)
            c1 := NowMs() - c0
            if (c1 > worstCost)
                worstCost := c1
            if (c1 > StallLog)
                LogMsg("envio lento: " Round(c1) " ms para " notes.Length " teclas em t=" Round(act.t) " ms")
            sumCost += c1
            sumKeys += notes.Length
            if (Held.Count > maxHeld)
                maxHeld := Held.Count
            if (act.o.t >= nextBeat) {                ; "batimento" no log a cada 10 s de música
                LogMsg("t=" Round(act.o.t / 1000) " s | atraso " Round(lat) " ms | teclas seguradas " Held.Count)
                nextBeat := act.o.t + 10000
            }
            if (ShowProgress && act.o.t >= nextTip) {
                ToolTip "Tocando " FmtTime(act.o.t) " / " FmtTime(total), 20, 20
                nextTip := act.o.t + 1000
            }
        } else {
            KeyUp(act.k)
        }
    }

    Sleep 300                                ; deixa o último acorde terminar de soar antes de soltar tudo
    ReleaseAll()
    LogMsg("fim. pior atraso: " Round(worst) " ms | grupos atrasados >15 ms: " nLate " | notas cortadas por atraso (LateSkip): " nSkip " | maior tempo p/ enviar um acorde: " Round(worstCost) " ms | custo medio por tecla: " (sumKeys ? Round(sumCost / sumKeys, 2) : 0) " ms (SendCost=" SendCost ") | travadas (relogio reiniciado): " nRebase " | resolucao do Sleep: " Round(SleepRes, 2) " ms | maximo de teclas seguradas ao mesmo tempo: " maxHeld)
    FlushLog()
    Playing := false
    ToolTip "Fim da música"
    SetTimer () => ToolTip(), -1500
}

; ---------- Atalhos de Controle ----------
; Aviso ao carregar: se NÃO aparecer, o script não está rodando (AHK v2 instalado?)
ToolTip "Piano v8.1 legato (Mr. Crowley - Ozzy Osbourne) carregado!  F1=Tocar  F2=Parar  F3=Pausar  F4=Teste  Esc=Sair" . (A_IsAdmin ? "  [admin]" : "  [SEM admin]")
SetTimer () => ToolTip(), -4000

$F1:: {
    global Playing
    if Playing {                       ; já tocando: ignora (F2 para)
        ToolTip "Já está tocando (F2 para parar)"
        SetTimer () => ToolTip(), -1200
        return
    }
    try PlaySong()
    catch as e {
        Playing := false
        ReleaseAll()
        MsgBox "Erro ao tocar:`n" e.Message "`nLinha " e.Line
    }
}

; F4 = teste rápido: toca uma escala C3..G3 (com sustenidos) para ver se o jogo recebe as teclas
$F4:: {
    global Playing
    if Playing
        return
    ToolTip "Teste: clique no piano, tocando em 2s..."
    Sleep 2000
    ToolTip
    for n in ["C3", "C#3", "D3", "D#3", "E3", "F3", "F#3", "G3"] {
        s := NoteToSpec(SubStr(n, 1, 1), SubStr(n, 2, 1) = "#", Integer(SubStr(n, -1)))
        k := RawKey(s)
        PressGroup([{spec: s, raw: k}])
        Sleep 250
        KeyUp(k)
        Sleep 100
    }
}

$F2:: {
    global Playing
    Playing := false
    ReleaseAll()
    ToolTip "Parado"
    SetTimer () => ToolTip(), -1000
}

$F3:: {
    global Paused
    Paused := !Paused
    ToolTip Paused ? "Pausado" : "Continuando"
    SetTimer () => ToolTip(), -1000
}

$Esc::ExitApp
